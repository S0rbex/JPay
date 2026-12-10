package ukma.jpay.payments.repository;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import ukma.jpay.payments.domain.Payment;
import ukma.jpay.payments.domain.PaymentDetails;
import ukma.jpay.payments.domain.PaymentDetails.AttemptSummary;
import ukma.jpay.payments.domain.PaymentDetails.MerchantSummary;
import ukma.jpay.payments.domain.PaymentDetails.ProviderSummary;
import ukma.jpay.payments.domain.TransactionStatus;
import ukma.jpay.payments.persistence.AttemptResult;
import ukma.jpay.payments.persistence.PaymentAttemptEntity;
import ukma.jpay.payments.persistence.PaymentEntity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@Transactional(readOnly = true)
class JpaPaymentStore implements PaymentRepository {

    private final JpaPaymentRepository payments;
    private final PaymentProviderRepository providers;
    private final MerchantRepository merchants;
    private final PaymentAttemptRepository attempts;
    private final CheckoutSessionRepository checkouts;

    JpaPaymentStore(JpaPaymentRepository payments, PaymentProviderRepository providers,
                    MerchantRepository merchants, PaymentAttemptRepository attempts,
                    CheckoutSessionRepository checkouts) {
        this.payments = payments;
        this.providers = providers;
        this.merchants = merchants;
        this.attempts = attempts;
        this.checkouts = checkouts;
    }

    @Override
    @Transactional
    public Payment create(Payment payment, UUID merchantId) {
        var provider = providers.getReferenceById(payment.providerId());
        var entity = new PaymentEntity(payment, provider);
        entity.setMerchant(merchants.getReferenceById(merchantId));
        entity.addAttempt(new PaymentAttemptEntity(
                provider, 1, AttemptResult.SUBMITTED, payment.createdAt()));
        return payments.save(entity).toPayment();
    }

    @Override
    @Transactional
    public void deleteById(UUID paymentId) {
        checkouts.deleteByPaymentId(paymentId);
        payments.deleteById(paymentId);
    }

    @Override
    @Transactional
    public Payment save(Payment payment) {
        var provider = providers.getReferenceById(payment.providerId());
        var entity = payments.findById(payment.id())
                .orElseGet(() -> new PaymentEntity(payment, provider));
        entity.updateFrom(payment, provider);
        return payments.save(entity).toPayment();
    }

    @Override
    public Optional<Payment> findById(UUID paymentId) {
        return payments.findWithDetailsById(paymentId).map(PaymentEntity::toPayment);
    }

    @Override
    @Transactional
    public boolean updateStatus(UUID paymentId, TransactionStatus from, TransactionStatus to) {
        return payments.updateStatusIfCurrent(paymentId, from, to) == 1;
    }

    @Override
    @Transactional
    public void completeLatestAttempt(UUID paymentId, String providerId, AttemptResult result) {
        completeLatestAttempt(paymentId, providerId, result, null);
    }

    @Override
    @Transactional
    public void completeLatestAttempt(UUID paymentId, String providerId, AttemptResult result, String detail) {
        attempts.findWithDetailsByPaymentId(paymentId).reversed().stream()
                .filter(attempt -> attempt.getResult() == AttemptResult.SUBMITTED)
                .filter(attempt -> attempt.getProvider().getId().equals(providerId))
                .findFirst()
                .ifPresent(attempt -> attempt.complete(result, detail));
    }

    @Override
    public List<PaymentDetails> findAllWithDetails() {
        return payments.findAllWithDetails().stream().map(JpaPaymentStore::toDetails).toList();
    }

    @Override
    public long countProcessingCreatedBefore(Instant cutoff) {
        return payments.countByStatusAndCreatedAtBefore(TransactionStatus.PROCESSING, cutoff);
    }

    private static PaymentDetails toDetails(PaymentEntity entity) {
        var merchant = entity.getMerchant();
        var provider = entity.getProvider();
        var attempts = entity.getAttempts().stream()
                .map(attempt -> new AttemptSummary(
                        attempt.getId(), attempt.getAttemptNumber(), attempt.getResult().name(),
                        new ProviderSummary(attempt.getProvider().getId(), attempt.getProvider().getName()),
                        attempt.getCreatedAt(), attempt.getCardLabel(), attempt.getDetail()))
                .toList();
        return new PaymentDetails(entity.toPayment(),
                merchant == null ? null : new MerchantSummary(merchant.getId(), merchant.getName()),
                new ProviderSummary(provider.getId(), provider.getName()), attempts);
    }
}
