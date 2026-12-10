package ukma.jpay.payments.service;

import ukma.jpay.payments.domain.Payment;
import ukma.jpay.payments.domain.PaymentDetails;
import ukma.jpay.payments.domain.ResolutionOutcome;
import ukma.jpay.payments.domain.TransactionStatus;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

public interface PaymentService {

    Payment create(UUID merchantId, BigDecimal amount, String currency, String merchantReference);

    Payment get(UUID paymentId);

    List<PaymentDetails> list();

    /**
     * How many payments have waited for their provider longer than {@code threshold}: still {@code PROCESSING}
     * and created more than {@code threshold} ago. Same rule as {@link Payment#stuckFor}, counted in the database.
     */
    long countStuck(Duration threshold);

    Payment updateReference(UUID paymentId, String merchantReference);

    void delete(UUID paymentId);

    void updateStatus(UUID paymentId, String providerId, TransactionStatus status);

    /**
     * Records by hand what the provider said about a payment stuck in {@code PROCESSING}, for when its notification
     * never arrived. Works like that notification: the payment and its latest attempt get the outcome and the
     * merchant is told. The note (e.g. the provider's ticket number) is kept on the attempt with who resolved it.
     *
     * @throws ukma.jpay.payments.error.PaymentNotProcessingException unless the payment is {@code PROCESSING}
     */
    Payment resolve(UUID paymentId, ResolutionOutcome outcome, String note, String resolvedBy);

    /**
     * Gives the buyer their money back: asks the payment's provider to refund it and moves it to REFUNDED.
     *
     * @throws ukma.jpay.payments.error.InvalidStateTransitionException unless the payment has SUCCEEDED
     */
    Payment refund(UUID paymentId);
}
