package ukma.jpay.payments.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ukma.jpay.audit.AuditAction;
import ukma.jpay.payments.domain.Merchant;
import ukma.jpay.payments.error.DuplicateMerchantEmailException;
import ukma.jpay.payments.error.MerchantCurrencyException;
import ukma.jpay.payments.error.MerchantNotFoundException;
import ukma.jpay.payments.error.ProviderNotFoundException;
import ukma.jpay.payments.error.ResourceInUseException;
import ukma.jpay.payments.persistence.MerchantEntity;
import ukma.jpay.payments.persistence.PaymentProviderEntity;
import ukma.jpay.payments.provider.PaymentProviderClient;
import ukma.jpay.payments.repository.JpaPaymentRepository;
import ukma.jpay.payments.repository.MerchantApiKeyRepository;
import ukma.jpay.payments.repository.MerchantRepository;
import ukma.jpay.payments.repository.PaymentProviderRepository;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class MerchantServiceImpl implements MerchantService {

    private final MerchantRepository merchants;
    private final PaymentProviderRepository providers;
    private final JpaPaymentRepository payments;
    private final MerchantApiKeyRepository apiKeys;
    private final List<PaymentProviderClient> providerClients;

    MerchantServiceImpl(MerchantRepository merchants, PaymentProviderRepository providers,
                        JpaPaymentRepository payments, MerchantApiKeyRepository apiKeys,
                        List<PaymentProviderClient> providerClients) {
        this.merchants = merchants;
        this.providers = providers;
        this.payments = payments;
        this.apiKeys = apiKeys;
        this.providerClients = List.copyOf(providerClients);
    }

    @Override
    @Transactional
    @AuditAction("MERCHANT_CREATE")
    public Merchant create(String name, String contactEmail, String defaultCurrency,
                           List<String> providerIds) {
        String email = normalize(contactEmail);
        if (merchants.existsByContactEmailIgnoreCase(email)) {
            throw new DuplicateMerchantEmailException(email);
        }
        List<PaymentProviderEntity> chosen = resolveProviders(providerIds);
        requireAccepted(defaultCurrency, chosen);
        var merchant = new MerchantEntity(name, email, defaultCurrency);
        chosen.forEach(merchant::enableProvider);
        return toDomain(merchants.save(merchant));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Merchant> list() {
        return merchants.findAllWithProviders().stream().map(MerchantServiceImpl::toDomain).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Merchant get(UUID merchantId) {
        return toDomain(find(merchantId));
    }

    @Override
    @Transactional
    @AuditAction("MERCHANT_UPDATE")
    public Merchant update(UUID merchantId, String name, String contactEmail, String defaultCurrency,
                           List<String> providerIds) {
        MerchantEntity merchant = find(merchantId);
        String email = normalize(contactEmail);
        if (merchants.existsByContactEmailIgnoreCaseAndIdNot(email, merchantId)) {
            throw new DuplicateMerchantEmailException(email);
        }
        List<PaymentProviderEntity> chosen = resolveProviders(providerIds);
        requireAccepted(defaultCurrency, chosen);
        Map<String, PaymentProviderEntity> desired = chosen.stream()
                .collect(Collectors.toMap(PaymentProviderEntity::getId, Function.identity()));

        merchant.update(name, email, defaultCurrency);
        new ArrayList<>(merchant.getProviders()).stream()
                .filter(provider -> !desired.containsKey(provider.getId()))
                .forEach(merchant::disableProvider);
        desired.values().forEach(merchant::enableProvider);
        return toDomain(merchant);
    }

    @Override
    @Transactional
    @AuditAction("MERCHANT_DELETE")
    public void delete(UUID merchantId) {
        MerchantEntity merchant = find(merchantId);
        if (payments.existsByMerchantId(merchantId)) {
            throw new ResourceInUseException("Merchant", merchantId.toString());
        }
        apiKeys.deleteByMerchantId(merchantId);
        merchants.delete(merchant);
    }

    private MerchantEntity find(UUID merchantId) {
        return merchants.findWithProvidersById(merchantId)
                .orElseThrow(() -> new MerchantNotFoundException(merchantId));
    }

    private List<PaymentProviderEntity> resolveProviders(List<String> providerIds) {
        var ids = new LinkedHashSet<>(providerIds);
        List<PaymentProviderEntity> found = providers.findAllById(ids);
        Map<String, PaymentProviderEntity> byId = found.stream()
                .collect(Collectors.toMap(PaymentProviderEntity::getId, Function.identity()));
        ids.stream()
                .filter(id -> !byId.containsKey(id))
                .findFirst()
                .ifPresent(id -> {
                    throw new ProviderNotFoundException(id);
                });
        return found;
    }

    /** A merchant must be able to take payments in its own currency through at least one of its providers. */
    private void requireAccepted(String currency, List<PaymentProviderEntity> chosen) {
        boolean accepted = chosen.stream()
                .map(PaymentProviderEntity::getId)
                .anyMatch(id -> providerClients.stream()
                        .anyMatch(client -> client.providerId().equals(id) && client.supports(currency)));
        if (!accepted) {
            throw new MerchantCurrencyException(currency);
        }
    }

    private static String normalize(String contactEmail) {
        return contactEmail.trim().toLowerCase(Locale.ROOT);
    }

    private static Merchant toDomain(MerchantEntity entity) {
        List<String> providerIds = entity.getProviders().stream()
                .map(PaymentProviderEntity::getId)
                .sorted()
                .toList();
        return new Merchant(entity.getId(), entity.getName(), entity.getContactEmail(),
                entity.getDefaultCurrency(), providerIds);
    }
}
