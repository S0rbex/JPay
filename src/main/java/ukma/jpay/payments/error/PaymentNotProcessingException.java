package ukma.jpay.payments.error;

import ukma.jpay.common.error.BusinessException;
import ukma.jpay.common.error.ProblemType;
import ukma.jpay.payments.domain.TransactionStatus;

import java.util.Map;
import java.util.UUID;

/**
 * Only a payment that is waiting for its provider ({@code PROCESSING}) can be resolved by hand: an initiated one
 * hasn't reached a provider yet, and the other statuses are final.
 */
public class PaymentNotProcessingException extends BusinessException {

    private final UUID paymentId;
    private final TransactionStatus status;

    public PaymentNotProcessingException(UUID paymentId, TransactionStatus status) {
        super(ProblemType.PAYMENT_NOT_PROCESSING,
                "Payment %s is %s; only a processing payment can be resolved".formatted(paymentId, status));
        this.paymentId = paymentId;
        this.status = status;
    }

    public TransactionStatus status() {
        return status;
    }

    @Override
    public Map<String, Object> properties() {
        return Map.of("paymentId", paymentId.toString(), "currentStatus", status.name());
    }
}
