package ukma.jpay.payments.provider;

import ukma.jpay.payments.domain.CardDetails;
import ukma.jpay.payments.domain.ChargeResult;
import ukma.jpay.payments.domain.Payment;

import java.util.Set;

public interface PaymentProviderClient {

    String providerId();

    boolean supports(String currency);

    /** Currencies this provider accepts; shown in the web UI. Empty when unknown. */
    default Set<String> supportedCurrencies() {
        return Set.of();
    }

    void submit(Payment payment);

    /**
     * Charges the buyer's card for the payment (checkout page). By default the provider only accepts the payment
     * for processing and reports the result later through a webhook. A provider that can't be reached throws
     * {@code ProviderUnavailableException} or {@code ProviderTimeoutException}, and JPay tries the next one.
     */
    default ChargeResult charge(Payment payment, CardDetails card) {
        submit(payment);
        return ChargeResult.pending();
    }

    /** Gives the buyer their money back for a succeeded payment. */
    default void refund(Payment payment) {
    }
}
