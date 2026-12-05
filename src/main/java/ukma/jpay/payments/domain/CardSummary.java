package ukma.jpay.payments.domain;

/**
 * The card as JPay keeps and shows it: never the full number or the security code.
 */
public record CardSummary(String brand, String last4, int expMonth, int expYear, String holderName) {

    /** "Visa •••• 4242". */
    public String label() {
        return brand + " •••• " + last4;
    }

    /** "12/28". */
    public String expiry() {
        return "%02d/%02d".formatted(expMonth, expYear % 100);
    }
}
