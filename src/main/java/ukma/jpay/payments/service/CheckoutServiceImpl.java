package ukma.jpay.payments.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ukma.jpay.audit.AuditAction;
import ukma.jpay.payments.domain.CardDetails;
import ukma.jpay.payments.domain.ChargeResult;
import ukma.jpay.payments.domain.CheckoutSession;
import ukma.jpay.payments.domain.Payment;
import ukma.jpay.payments.domain.PaymentStatusChanged;
import ukma.jpay.payments.domain.TransactionStatus;
import ukma.jpay.payments.error.CheckoutClosedException;
import ukma.jpay.payments.error.CheckoutNotFoundException;
import ukma.jpay.payments.error.MerchantNotFoundException;
import ukma.jpay.payments.error.ProviderRejectedException;
import ukma.jpay.payments.error.ProviderTimeoutException;
import ukma.jpay.payments.error.ProviderUnavailableException;
import ukma.jpay.payments.error.UnsupportedCurrencyException;
import ukma.jpay.payments.persistence.AttemptResult;
import ukma.jpay.payments.persistence.CheckoutSessionEntity;
import ukma.jpay.payments.persistence.MerchantEntity;
import ukma.jpay.payments.persistence.PaymentAttemptEntity;
import ukma.jpay.payments.persistence.PaymentEntity;
import ukma.jpay.payments.persistence.PaymentProviderEntity;
import ukma.jpay.payments.provider.PaymentProviderClient;
import ukma.jpay.payments.repository.CheckoutSessionRepository;
import ukma.jpay.payments.repository.JpaPaymentRepository;
import ukma.jpay.payments.repository.MerchantRepository;
import ukma.jpay.payments.repository.PaymentAttemptRepository;
import ukma.jpay.payments.repository.PaymentProviderRepository;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class CheckoutServiceImpl implements CheckoutService {

    private static final Logger log = LoggerFactory.getLogger(CheckoutServiceImpl.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    static final String UNREACHABLE = "We couldn't reach the payment network. Please try again in a few minutes.";

    private final CheckoutSessionRepository sessions;
    private final JpaPaymentRepository payments;
    private final PaymentAttemptRepository attempts;
    private final MerchantRepository merchants;
    private final PaymentProviderRepository providers;
    private final List<PaymentProviderClient> clients;
    private final ApplicationEventPublisher events;
    private final Duration ttl;

    CheckoutServiceImpl(CheckoutSessionRepository sessions, JpaPaymentRepository payments,
                        PaymentAttemptRepository attempts, MerchantRepository merchants,
                        PaymentProviderRepository providers, List<PaymentProviderClient> clients,
                        ApplicationEventPublisher events,
                        @Value("${jpay.checkout.ttl:PT1H}") Duration ttl) {
        this.sessions = sessions;
        this.payments = payments;
        this.attempts = attempts;
        this.merchants = merchants;
        this.providers = providers;
        this.clients = List.copyOf(clients);
        this.events = events;
        this.ttl = ttl;
    }

    @Override
    @Transactional
    @AuditAction(value = "CHECKOUT_OPEN", recordResult = false)
    public CheckoutSession open(UUID merchantId, BigDecimal amount, String currency, String merchantReference,
                                String description, String returnUrl) {
        var merchant = merchants.findById(merchantId).orElseThrow(() -> new MerchantNotFoundException(merchantId));
        Route first = route(merchantId, currency).stream().findFirst()
                .orElseThrow(() -> new UnsupportedCurrencyException(currency));

        Instant now = Instant.now();
        var payment = new PaymentEntity(new Payment(UUID.randomUUID(), TransactionStatus.INITIATED, amount, currency,
                merchantReference, first.entity().getId(), now), first.entity());
        payment.setMerchant(merchant);
        payments.save(payment);

        var session = sessions.save(new CheckoutSessionEntity(payment, newToken(), description, returnUrl,
                now, now.plus(ttl)));
        log.info("Checkout opened: payment={}, merchant={}, {} {}", payment.getId(), merchant.getName(),
                amount, currency);
        return toDomain(session);
    }

    @Override
    @Transactional(readOnly = true)
    public CheckoutSession find(String token) {
        return sessions.findWithPaymentByToken(token).map(CheckoutServiceImpl::toDomain)
                .orElseThrow(CheckoutNotFoundException::new);
    }

    @Override
    @Transactional(readOnly = true)
    public CheckoutSession findForMerchant(UUID merchantId, UUID paymentId) {
        return sessions.findWithPaymentByPaymentId(paymentId)
                .map(CheckoutServiceImpl::toDomain)
                .filter(session -> merchantId.equals(session.merchantId()))
                .orElseThrow(CheckoutNotFoundException::new);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, CheckoutSession> findByPaymentIds(Collection<UUID> paymentIds) {
        if (paymentIds.isEmpty()) {
            return Map.of();
        }
        return sessions.findWithPaymentByPaymentIdIn(paymentIds).stream()
                .map(CheckoutServiceImpl::toDomain)
                .collect(Collectors.toMap(CheckoutSession::paymentId, Function.identity()));
    }

    @Override
    @Transactional
    @AuditAction(value = "CHECKOUT_PAY", recordArguments = false, recordResult = false)
    public CheckoutSession pay(String token, String customerEmail, CardDetails card) {
        var session = sessions.findForUpdateByToken(token).orElseThrow(CheckoutNotFoundException::new);
        var payment = session.getPayment();
        Payment current = payment.toPayment();
        Instant now = Instant.now();
        if (current.status() != TransactionStatus.INITIATED) {
            throw new CheckoutClosedException(current.id(), current.status(), false);
        }
        if (now.isAfter(session.getExpiresAt())) {
            throw new CheckoutClosedException(current.id(), current.status(), true);
        }

        session.recordBuyer(customerEmail, card.summary());
        UUID merchantId = payment.getMerchant().getId();
        List<Route> route = route(merchantId, current.currency());
        if (route.isEmpty()) {
            session.fail("This shop can't take payments in %s right now.".formatted(current.currency()));
            return toDomain(session);
        }

        int attemptNumber = attempts.findMaxAttemptNumber(current.id());
        for (Route next : route) {
            var attempt = new PaymentAttemptEntity(next.entity(), ++attemptNumber, AttemptResult.SUBMITTED, now);
            attempt.setCardLabel(card.summary().label());
            payment.addAttempt(attempt);
            payment.updateFrom(withProvider(current, next.entity().getId()), next.entity());
            current = payment.toPayment();

            ChargeResult result;
            try {
                result = next.client().charge(current, card);
            } catch (ProviderUnavailableException | ProviderTimeoutException | ProviderRejectedException e) {
                // The provider didn't answer, so the card wasn't charged: the next provider may take it.
                log.warn("Checkout {}: {} failed, trying the next provider: {}", current.id(),
                        next.entity().getId(), e.getMessage());
                attempt.fail(next.entity().getName() + " is unavailable");
                continue;
            }

            switch (result.outcome()) {
                case APPROVED -> {
                    attempt.setResult(AttemptResult.SUCCEEDED);
                    current = move(payment, current, TransactionStatus.PROCESSING);
                    move(payment, current, TransactionStatus.SUCCEEDED);
                    session.complete(now);
                }
                case PENDING -> {
                    move(payment, current, TransactionStatus.PROCESSING);
                    session.complete(now);
                }
                case DECLINED -> {
                    attempt.fail(result.reason());
                    session.decline(result.reason());
                }
            }
            log.info("Checkout {}: {} answered {} for {}", current.id(), next.entity().getId(), result.outcome(),
                    card);
            return toDomain(session);
        }

        session.fail(UNREACHABLE);
        return toDomain(session);
    }

    /** The merchant's providers that accept the currency, in priority order, with their clients. */
    private List<Route> route(UUID merchantId, String currency) {
        return providers.findEnabledForMerchant(merchantId).stream()
                .flatMap(entity -> clients.stream()
                        .filter(client -> client.providerId().equals(entity.getId()))
                        .filter(client -> client.supports(currency))
                        .findFirst()
                        .map(client -> new Route(entity, client))
                        .stream())
                .toList();
    }

    private Payment move(PaymentEntity entity, Payment from, TransactionStatus to) {
        Payment moved = from.transitionTo(to);
        entity.updateFrom(moved, entity.getProvider());
        events.publishEvent(new PaymentStatusChanged(from.id(), from.status(), to));
        return moved;
    }

    private static Payment withProvider(Payment payment, String providerId) {
        return new Payment(payment.id(), payment.status(), payment.amount(), payment.currency(),
                payment.merchantReference(), providerId, payment.createdAt());
    }

    /** "cs_" and 32 random URL-safe characters: unguessable, so the link itself is the permission to pay. */
    private static String newToken() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return "cs_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static CheckoutSession toDomain(CheckoutSessionEntity session) {
        PaymentEntity entity = session.getPayment();
        Payment payment = entity.toPayment();
        var merchant = Optional.ofNullable(entity.getMerchant());
        return new CheckoutSession(
                payment.id(),
                session.getToken(),
                merchant.map(MerchantEntity::getId).orElse(null),
                merchant.map(MerchantEntity::getName).orElse(null),
                payment.amount(),
                payment.currency(),
                payment.merchantReference(),
                session.getDescription(),
                session.getReturnUrl(),
                payment.status(),
                payment.providerId(),
                session.getCustomerEmail(),
                session.getCard(),
                session.getLastError(),
                session.isCardDeclined(),
                session.getCreatedAt(),
                session.getExpiresAt(),
                session.getCompletedAt());
    }

    private record Route(PaymentProviderEntity entity, PaymentProviderClient client) {
    }
}
