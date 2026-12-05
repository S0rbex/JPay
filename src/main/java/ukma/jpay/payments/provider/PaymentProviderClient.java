package ukma.jpay.payments.provider;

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
}
