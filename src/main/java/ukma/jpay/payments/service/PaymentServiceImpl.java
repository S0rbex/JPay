package ukma.jpay.payments.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ukma.jpay.audit.AuditAction;
import ukma.jpay.payments.domain.Payment;
import ukma.jpay.payments.domain.PaymentDetails;
import ukma.jpay.payments.domain.PaymentStatusChanged;
import ukma.jpay.payments.domain.TransactionStatus;
import ukma.jpay.payments.error.InvalidStateTransitionException;
import ukma.jpay.payments.error.MerchantNotFoundException;
import ukma.jpay.payments.error.PaymentNotDeletableException;
import ukma.jpay.payments.error.PaymentNotFoundException;
import ukma.jpay.payments.error.PaymentSettledException;
import ukma.jpay.payments.error.ProviderMismatchException;
import ukma.jpay.payments.error.UnsupportedCurrencyException;
import ukma.jpay.payments.persistence.AttemptResult;
import ukma.jpay.payments.persistence.PaymentProviderEntity;
import ukma.jpay.payments.provider.PaymentProviderClient;
import ukma.jpay.payments.repository.MerchantRepository;
import ukma.jpay.payments.repository.PaymentProviderRepository;
import ukma.jpay.payments.repository.PaymentRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
class PaymentServiceImpl implements PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentServiceImpl.class);

    private final PaymentRepository paymentRepository;
    private final MerchantRepository merchantRepository;
    private final PaymentProviderRepository providerRepository;
    private final List<PaymentProviderClient> providerClients;
    private final ApplicationEventPublisher eventPublisher;

    PaymentServiceImpl(
            PaymentRepository paymentRepository,
            MerchantRepository merchantRepository,
            PaymentProviderRepository providerRepository,
            List<PaymentProviderClient> providerClients,
            ApplicationEventPublisher eventPublisher) {
        this.paymentRepository = paymentRepository;
        this.merchantRepository = merchantRepository;
        this.providerRepository = providerRepository;
        this.providerClients = List.copyOf(providerClients);
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional
    @AuditAction("PAYMENT_CREATE")
    public Payment create(UUID merchantId, BigDecimal amount, String currency, String merchantReference) {
        log.debug("Creating payment: merchantId={}, amount={} {}, reference={}",
                merchantId, amount, currency, merchantReference);
        if (!merchantRepository.existsById(merchantId)) {
            throw new MerchantNotFoundException(merchantId);
        }
        List<String> enabledProviderIds = providerRepository.findEnabledForMerchant(merchantId).stream()
                .map(PaymentProviderEntity::getId)
                .toList();
        PaymentProviderClient provider = enabledProviderIds.stream()
                .flatMap(id -> providerClients.stream().filter(client -> client.providerId().equals(id)))
                .filter(client -> client.supports(currency))
                .findFirst()
                .orElseThrow(() -> new UnsupportedCurrencyException(currency));
        log.debug("Selected provider {} for currency {} (enabled for merchant: {})",
                provider.providerId(), currency, enabledProviderIds);

        Payment payment = new Payment(
                UUID.randomUUID(),
                TransactionStatus.INITIATED,
                amount,
                currency,
                merchantReference,
                provider.providerId(),
                Instant.now());
        paymentRepository.create(payment, merchantId);

        provider.submit(payment);

        Payment processing = payment.transitionTo(TransactionStatus.PROCESSING);
        paymentRepository.save(processing);
        eventPublisher.publishEvent(new PaymentStatusChanged(
                processing.id(), TransactionStatus.INITIATED, TransactionStatus.PROCESSING));
        log.debug("Payment saved: id={}, status={}, provider={}",
                processing.id(), processing.status(), processing.providerId());

        return processing;
    }

    @Override
    public Payment get(UUID paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new PaymentNotFoundException(paymentId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<PaymentDetails> list() {
        return paymentRepository.findAllWithDetails();
    }

    @Override
    @Transactional
    @AuditAction("PAYMENT_UPDATE_REFERENCE")
    public Payment updateReference(UUID paymentId, String merchantReference) {
        Payment current = get(paymentId);
        if (current.status().isSettled()) {
            throw new PaymentSettledException(paymentId, current.status());
        }
        return paymentRepository.save(new Payment(
                current.id(), current.status(), current.amount(), current.currency(),
                merchantReference, current.providerId(), current.createdAt()));
    }

    @Override
    @Transactional
    @AuditAction("PAYMENT_DELETE")
    public void delete(UUID paymentId) {
        Payment current = get(paymentId);
        if (current.status() != TransactionStatus.FAILED) {
            throw new PaymentNotDeletableException(paymentId, current.status());
        }
        paymentRepository.deleteById(paymentId);
    }

    @Override
    @Transactional
    @AuditAction("PAYMENT_UPDATE_STATUS")
    public void updateStatus(UUID paymentId, String providerId, TransactionStatus status) {
        Payment current = get(paymentId);
        if (!current.providerId().equals(providerId)) {
            throw new ProviderMismatchException(paymentId, current.providerId(), providerId);
        }
        if (current.status() == status) {
            return;
        }
        current.transitionTo(status);
        if (!paymentRepository.updateStatus(paymentId, current.status(), status)) {
            TransactionStatus actual = get(paymentId).status();
            if (actual == status) {
                return;
            }
            throw new InvalidStateTransitionException(paymentId, actual, status);
        }
        attemptResultFor(status).ifPresent(result ->
                paymentRepository.completeLatestAttempt(paymentId, providerId, result));
        eventPublisher.publishEvent(new PaymentStatusChanged(paymentId, current.status(), status));
    }

    @Override
    @Transactional
    @AuditAction("PAYMENT_REFUND")
    public Payment refund(UUID paymentId) {
        Payment current = get(paymentId);
        Payment refunded = current.transitionTo(TransactionStatus.REFUNDED);
        providerClients.stream()
                .filter(client -> client.providerId().equals(current.providerId()))
                .findFirst()
                .ifPresent(client -> client.refund(current));
        if (!paymentRepository.updateStatus(paymentId, TransactionStatus.SUCCEEDED, TransactionStatus.REFUNDED)) {
            throw new InvalidStateTransitionException(paymentId, get(paymentId).status(), TransactionStatus.REFUNDED);
        }
        eventPublisher.publishEvent(new PaymentStatusChanged(
                paymentId, TransactionStatus.SUCCEEDED, TransactionStatus.REFUNDED));
        log.info("Payment {} refunded through {}", paymentId, current.providerId());
        return refunded;
    }

    private static Optional<AttemptResult> attemptResultFor(TransactionStatus status) {
        return switch (status) {
            case SUCCEEDED -> Optional.of(AttemptResult.SUCCEEDED);
            case FAILED -> Optional.of(AttemptResult.FAILED);
            case INITIATED, PROCESSING, REFUNDED -> Optional.empty();
        };
    }
}
