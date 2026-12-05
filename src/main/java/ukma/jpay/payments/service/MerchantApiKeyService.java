package ukma.jpay.payments.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ukma.jpay.audit.AuditAction;
import ukma.jpay.payments.error.MerchantNotFoundException;
import ukma.jpay.payments.persistence.MerchantApiKeyEntity;
import ukma.jpay.payments.repository.MerchantApiKeyRepository;
import ukma.jpay.payments.repository.MerchantRepository;
import ukma.jpay.security.ApiKeyAuthenticator;
import ukma.jpay.security.MerchantPrincipal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Secret keys merchants' servers use to call the checkout API, like Stripe's {@code sk_…} keys.
 * A key is shown once when it is created; JPay keeps only its SHA-256 hash, so a database leak doesn't
 * leak working keys. A key has 256 random bits, so a fast hash is enough (no BCrypt needed).
 */
@Service
public class MerchantApiKeyService implements ApiKeyAuthenticator {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int VISIBLE_PREFIX = PREFIX.length() + 4;

    private final MerchantApiKeyRepository keys;
    private final MerchantRepository merchants;

    MerchantApiKeyService(MerchantApiKeyRepository keys, MerchantRepository merchants) {
        this.keys = keys;
        this.merchants = merchants;
    }

    /** Creates a new key for the merchant, replacing the old one, and returns it. It can't be read again later. */
    @Transactional
    @AuditAction(value = "MERCHANT_API_KEY_ISSUE", recordResult = false)
    public String issue(UUID merchantId) {
        var merchant = merchants.findById(merchantId).orElseThrow(() -> new MerchantNotFoundException(merchantId));
        byte[] secret = new byte[32];
        RANDOM.nextBytes(secret);
        String key = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        var entity = keys.findByMerchantId(merchantId).orElseGet(() -> new MerchantApiKeyEntity(merchant));
        entity.replace(hash(key), key.substring(0, VISIBLE_PREFIX), Instant.now());
        keys.save(entity);
        return key;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MerchantPrincipal> authenticate(String rawKey) {
        if (rawKey == null || !rawKey.startsWith(PREFIX)) {
            return Optional.empty();
        }
        return keys.findWithMerchantByKeyHash(hash(rawKey))
                .map(key -> new MerchantPrincipal(key.getMerchant().getId(), key.getMerchant().getName()));
    }

    /** merchantId → visible start of its key ("jpay_sk_Ab3x"), for the merchant list. */
    @Transactional(readOnly = true)
    public Map<UUID, String> prefixes() {
        return keys.findAllWithMerchant().stream()
                .collect(Collectors.toMap(key -> key.getMerchant().getId(), MerchantApiKeyEntity::getKeyPrefix));
    }

    static String hash(String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is always available", impossible);
        }
    }
}
