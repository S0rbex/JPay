package ukma.jpay.payments.provider;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import ukma.jpay.payments.domain.CardDetails;
import ukma.jpay.payments.domain.ChargeResult;
import ukma.jpay.payments.domain.Payment;

import java.util.Set;

@Component
@ConditionalOnProperty(name = "jpay.providers.stripe.mode", havingValue = "mock", matchIfMissing = true)
class StripeMockProviderClient implements PaymentProviderClient {

    private static final Logger log = LoggerFactory.getLogger(StripeMockProviderClient.class);
    private static final Set<String> SUPPORTED_CURRENCIES = Set.of("USD", "EUR");

    @Override
    public String providerId() {
        return "stripe";
    }

    @Override
    public boolean supports(String currency) {
        return SUPPORTED_CURRENCIES.contains(currency);
    }

    @Override
    public Set<String> supportedCurrencies() {
        return SUPPORTED_CURRENCIES;
    }

    @Override
    public void submit(Payment payment) {
        log.info("Submitting payment {} ({} {}) to stripe", payment.id(), payment.amount(), payment.currency());
    }

    /** Test mode: the card number decides the answer (see {@link TestCards}). */
    @Override
    public ChargeResult charge(Payment payment, CardDetails card) {
        ChargeResult result = TestCards.answer(providerId(), card);
        log.info("Charging {} for payment {} ({} {}) at stripe: {}", card, payment.id(), payment.amount(),
                payment.currency(), result.outcome());
        return result;
    }

    @Override
    public void refund(Payment payment) {
        log.info("Refunding payment {} ({} {}) at stripe", payment.id(), payment.amount(), payment.currency());
    }
}
