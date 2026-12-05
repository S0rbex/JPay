package ukma.jpay.payments.domain;

import com.fasterxml.jackson.annotation.JsonValue;

import java.time.YearMonth;

/**
 * What the buyer typed on the checkout page. Lives only in memory while JPay charges the card:
 * the full number and the security code are never stored, logged or audited. Everything that is
 * kept goes through {@link #summary()}.
 *
 * @param number     digits only, 12–19 of them
 * @param expMonth   1–12
 * @param expYear    four digits, e.g. 2028
 * @param cvc        3 or 4 digits
 * @param holderName name as printed on the card
 */
public record CardDetails(String number, int expMonth, int expYear, String cvc, String holderName) {

    public CardDetails {
        number = digitsOnly(number);
        holderName = holderName == null ? null : holderName.trim();
    }

    public String brand() {
        return brandOf(number);
    }

    public String last4() {
        return number.length() >= 4 ? number.substring(number.length() - 4) : number;
    }

    /** The part JPay keeps: brand, last four digits, expiry and name. */
    public CardSummary summary() {
        return new CardSummary(brand(), last4(), expMonth, expYear, holderName);
    }

    /** Also what audit records and JSON see, so a card can never leak through serialization. */
    @JsonValue
    @Override
    public String toString() {
        return summary().label();
    }

    /** "4242 4242-4242 4242" → "4242424242424242". */
    public static String digitsOnly(String value) {
        return value == null ? "" : value.replaceAll("\\D", "");
    }

    /** 12–19 digits that pass the Luhn checksum every real card number has. */
    public static boolean isValidNumber(String value) {
        String digits = digitsOnly(value);
        if (digits.length() < 12 || digits.length() > 19) {
            return false;
        }
        int sum = 0;
        boolean doubleIt = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (doubleIt) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }

    /** A card is valid through the last day of its expiry month. */
    public static boolean isExpired(int expMonth, int expYear, YearMonth now) {
        return YearMonth.of(expYear, expMonth).isBefore(now);
    }

    /** Visa, Mastercard, American Express, or "Card" when the number doesn't say. */
    public static String brandOf(String value) {
        String digits = digitsOnly(value);
        if (digits.startsWith("4")) {
            return "Visa";
        }
        if (digits.matches("^(5[1-5]|2(2[2-9]|[3-6]\\d|7[01]|720)).*")) {
            return "Mastercard";
        }
        if (digits.matches("^3[47].*")) {
            return "American Express";
        }
        return "Card";
    }
}
