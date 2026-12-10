package ukma.jpay.payments.domain;

import ukma.jpay.payments.error.InvalidStateTransitionException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public record Payment(
        UUID id,
        TransactionStatus status,
        BigDecimal amount,
        String currency,
        String merchantReference,
        String providerId,
        Instant createdAt) {

    public Payment transitionTo(TransactionStatus target) {
        if (!status.canTransitionTo(target)) {
            throw new InvalidStateTransitionException(id, status, target);
        }
        return new Payment(id, target, amount, currency, merchantReference, providerId, createdAt);
    }

    /**
     * How long the payment has waited for its provider, when that's longer than {@code threshold}: a provider
     * usually answers sooner, so its notification has probably been lost and someone should check.
     */
    public Optional<Duration> stuckFor(Instant now, Duration threshold) {
        if (status != TransactionStatus.PROCESSING) {
            return Optional.empty();
        }
        Duration waited = Duration.between(createdAt, now);
        return waited.compareTo(threshold) > 0 ? Optional.of(waited) : Optional.empty();
    }
}
