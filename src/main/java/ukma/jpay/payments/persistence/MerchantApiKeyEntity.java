package ukma.jpay.payments.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A merchant's secret API key. Only its SHA-256 hash is stored, plus the first characters so staff can tell
 * keys apart; the key itself is shown once, when it is created. One key per merchant: a new one replaces it.
 */
@Entity
@Table(name = "merchant_api_keys")
public class MerchantApiKeyEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "merchant_id", nullable = false, unique = true)
    private MerchantEntity merchant;

    @NotNull
    @Column(name = "key_hash", nullable = false, unique = true, length = 64)
    private String keyHash;

    @NotNull
    @Column(name = "key_prefix", nullable = false, length = 16)
    private String keyPrefix;

    @NotNull
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected MerchantApiKeyEntity() {
    }

    public MerchantApiKeyEntity(MerchantEntity merchant) {
        this.merchant = Objects.requireNonNull(merchant);
    }

    public void replace(String keyHash, String keyPrefix, Instant createdAt) {
        this.keyHash = Objects.requireNonNull(keyHash);
        this.keyPrefix = Objects.requireNonNull(keyPrefix);
        this.createdAt = Objects.requireNonNull(createdAt);
    }

    public UUID getId() {
        return id;
    }

    public MerchantEntity getMerchant() {
        return merchant;
    }

    public String getKeyHash() {
        return keyHash;
    }

    public String getKeyPrefix() {
        return keyPrefix;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
