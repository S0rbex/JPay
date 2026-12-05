package ukma.jpay.payments.domain;

/**
 * A provider's answer to "charge this card". A provider that can't be reached throws
 * {@code ProviderUnavailableException} or {@code ProviderTimeoutException} instead, and JPay tries the next one.
 *
 * @param outcome what happened
 * @param reason  for a decline, the words the buyer sees ("Your card was declined.")
 */
public record ChargeResult(Outcome outcome, String reason) {

    public enum Outcome {
        /** The money is taken. */
        APPROVED,
        /** The bank said no. Trying another provider won't help; the buyer may try another card. */
        DECLINED,
        /** Accepted for processing; the provider reports the result later through a webhook. */
        PENDING
    }

    public static ChargeResult approved() {
        return new ChargeResult(Outcome.APPROVED, null);
    }

    public static ChargeResult declined(String reason) {
        return new ChargeResult(Outcome.DECLINED, reason);
    }

    public static ChargeResult pending() {
        return new ChargeResult(Outcome.PENDING, null);
    }
}
