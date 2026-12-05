package ukma.jpay.payments.error;

import ukma.jpay.common.error.BusinessException;
import ukma.jpay.common.error.ProblemType;
import ukma.jpay.payments.domain.TransactionStatus;

import java.util.UUID;

/** The buyer tried to pay a checkout that is already paid, refunded or past its deadline. */
public class CheckoutClosedException extends BusinessException {

    public CheckoutClosedException(UUID paymentId, TransactionStatus status, boolean expired) {
        super(ProblemType.CHECKOUT_CLOSED, expired
                ? "Checkout for payment %s has expired".formatted(paymentId)
                : "Payment %s is already %s".formatted(paymentId, status));
    }
}
