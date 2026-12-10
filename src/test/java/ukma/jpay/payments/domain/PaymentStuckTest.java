package ukma.jpay.payments.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentStuckTest {

    private static final Instant NOW = Instant.parse("2026-12-10T14:00:00Z");
    private static final Duration THRESHOLD = Duration.ofMinutes(30);

    @Test
    void processingOlderThanThresholdIsStuck() {
        Payment payment = payment(TransactionStatus.PROCESSING, NOW.minus(Duration.ofMinutes(31)));

        assertThat(payment.stuckFor(NOW, THRESHOLD)).contains(Duration.ofMinutes(31));
    }

    @Test
    void processingWithinThresholdIsNot() {
        Payment payment = payment(TransactionStatus.PROCESSING, NOW.minus(Duration.ofMinutes(30)));

        assertThat(payment.stuckFor(NOW, THRESHOLD)).isEmpty();
    }

    @Test
    void otherStatusesAreNeverStuck() {
        Instant longAgo = NOW.minus(Duration.ofHours(2));

        assertThat(payment(TransactionStatus.INITIATED, longAgo).stuckFor(NOW, THRESHOLD)).isEmpty();
        assertThat(payment(TransactionStatus.SUCCEEDED, longAgo).stuckFor(NOW, THRESHOLD)).isEmpty();
        assertThat(payment(TransactionStatus.FAILED, longAgo).stuckFor(NOW, THRESHOLD)).isEmpty();
    }

    private static Payment payment(TransactionStatus status, Instant createdAt) {
        return new Payment(UUID.randomUUID(), status, new BigDecimal("10.00"), "USD", "order-1", "stripe", createdAt);
    }
}
