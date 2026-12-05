package ukma.jpay.payments.error;

import ukma.jpay.common.error.BusinessException;
import ukma.jpay.common.error.ProblemType;

/** No checkout behind this link. The token is not repeated in the message: it is a secret. */
public class CheckoutNotFoundException extends BusinessException {

    public CheckoutNotFoundException() {
        super(ProblemType.CHECKOUT_NOT_FOUND, "There is no checkout behind this link");
    }
}
