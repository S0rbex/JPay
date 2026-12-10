package ukma.jpay.payments.repository;

import ukma.jpay.payments.domain.Payment;
import ukma.jpay.payments.domain.PaymentDetails;
import ukma.jpay.payments.domain.TransactionStatus;
import ukma.jpay.payments.persistence.AttemptResult;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository {

    Payment create(Payment payment, UUID merchantId);

    Payment save(Payment payment);

    void deleteById(UUID paymentId);

    Optional<Payment> findById(UUID paymentId);

    boolean updateStatus(UUID paymentId, TransactionStatus from, TransactionStatus to);

    /**
     * Sets the result of the latest still-{@code SUBMITTED} attempt that the payment made through the given
     * provider. Does nothing when there is no such attempt.
     */
    void completeLatestAttempt(UUID paymentId, String providerId, AttemptResult result);

    /** Like {@link #completeLatestAttempt(UUID, String, AttemptResult)}, and keeps a note on the attempt. */
    void completeLatestAttempt(UUID paymentId, String providerId, AttemptResult result, String detail);

    List<PaymentDetails> findAllWithDetails();

    /** Payments still {@code PROCESSING} that were created before {@code cutoff}. */
    long countProcessingCreatedBefore(Instant cutoff);
}
