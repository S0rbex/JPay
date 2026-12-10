package ukma.jpay.payments.domain;

import ukma.jpay.payments.persistence.AttemptResult;

/**
 * What the provider said about a payment that got stuck in {@code PROCESSING}, as staff found out by checking the
 * provider's dashboard or asking its support. Only the two final answers a provider can give.
 */
public enum ResolutionOutcome {

    /** The provider confirmed the money went through. */
    SUCCEEDED(TransactionStatus.SUCCEEDED, AttemptResult.SUCCEEDED),

    /** The provider said the payment failed. */
    FAILED(TransactionStatus.FAILED, AttemptResult.FAILED);

    private final TransactionStatus status;
    private final AttemptResult attemptResult;

    ResolutionOutcome(TransactionStatus status, AttemptResult attemptResult) {
        this.status = status;
        this.attemptResult = attemptResult;
    }

    public TransactionStatus status() {
        return status;
    }

    public AttemptResult attemptResult() {
        return attemptResult;
    }
}
