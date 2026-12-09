package ukma.jpay.payments.error;

import ukma.jpay.common.error.BusinessException;
import ukma.jpay.common.error.ProblemType;
import ukma.jpay.payments.domain.TransactionStatus;

import java.util.Map;
import java.util.UUID;

/** The payment has ended, so its order reference and attempts are history and can't be edited. */
public class PaymentSettledException extends BusinessException {

    private final UUID paymentId;
    private final TransactionStatus status;

    public PaymentSettledException(UUID paymentId, TransactionStatus status) {
        super(ProblemType.PAYMENT_SETTLED,
                "Payment %s is %s; its reference and attempts can no longer change".formatted(paymentId, status));
        this.paymentId = paymentId;
        this.status = status;
    }

    @Override
    public Map<String, Object> properties() {
        return Map.of("paymentId", paymentId.toString(), "currentStatus", status.name());
    }
}
