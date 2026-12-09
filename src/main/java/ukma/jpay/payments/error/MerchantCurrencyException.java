package ukma.jpay.payments.error;

import ukma.jpay.common.error.BusinessException;
import ukma.jpay.common.error.ProblemType;

import java.util.Map;

/** None of the providers chosen for a merchant accepts its default currency, so it couldn't take a payment. */
public class MerchantCurrencyException extends BusinessException {

    private final String currency;

    public MerchantCurrencyException(String currency) {
        super(ProblemType.UNSUPPORTED_CURRENCY, "None of the merchant's providers accepts " + currency);
        this.currency = currency;
    }

    @Override
    public Map<String, Object> properties() {
        return Map.of("currency", currency);
    }
}
