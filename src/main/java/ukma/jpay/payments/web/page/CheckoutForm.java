package ukma.jpay.payments.web.page;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import ukma.jpay.payments.domain.CardDetails;

import java.time.YearMonth;
import java.util.regex.Matcher;

/**
 * What the buyer fills in on the checkout page. The card number and security code are never sent back to the
 * browser: after an error the page shows those two fields empty.
 * Messages use the typographic apostrophe (’): Spring formats Bean Validation messages with MessageFormat,
 * which drops a plain one.
 */
public class CheckoutForm {

    private static final java.util.regex.Pattern EXPIRY =
            java.util.regex.Pattern.compile("^\\s*(0?[1-9]|1[0-2])\\s*/\\s*(\\d{2}|\\d{4})\\s*$");

    @NotBlank(message = "Enter your email so the shop can send you a receipt.")
    @Email(message = "Enter an email like name@example.com.")
    @Size(max = 254, message = "Use an email of up to 254 characters.")
    private String email;

    @NotBlank(message = "Enter the card number.")
    private String cardNumber;

    @NotBlank(message = "Enter the expiry date from the card, like 08 / 28.")
    @Pattern(regexp = "^\\s*(0?[1-9]|1[0-2])\\s*/\\s*(\\d{2}|\\d{4})\\s*$",
            message = "Enter the expiry date as month / year, like 08 / 28.")
    private String expiry;

    @NotBlank(message = "Enter the 3 or 4 digits from the back of the card.")
    @Pattern(regexp = "^\\d{3,4}$", message = "The security code is 3 or 4 digits.")
    private String cvc;

    @NotBlank(message = "Enter the name as it’s printed on the card.")
    @Size(max = 120, message = "Use a name of up to 120 characters.")
    private String holderName;

    /** {@code null} when the card number is fine, otherwise what to tell the buyer. */
    public String cardNumberProblem() {
        if (cardNumber == null || cardNumber.isBlank()) {
            return null; // @NotBlank reports it
        }
        return CardDetails.isValidNumber(cardNumber) ? null : "This card number isn’t valid. Check it and try again.";
    }

    /** {@code null} when the expiry date is in the future, otherwise what to tell the buyer. */
    public String expiryProblem(YearMonth now) {
        Matcher matcher = expiryMatcher();
        if (matcher == null) {
            return null; // @Pattern reports it
        }
        return CardDetails.isExpired(month(matcher), year(matcher), now) ? "This card has expired." : null;
    }

    public CardDetails toCard() {
        Matcher matcher = expiryMatcher();
        if (matcher == null) {
            throw new IllegalStateException("Expiry date was not validated");
        }
        return new CardDetails(cardNumber, month(matcher), year(matcher), cvc, holderName);
    }

    /** Drops what must not be shown again: the card number and the security code. */
    public void forgetSecrets() {
        cardNumber = null;
        cvc = null;
    }

    private Matcher expiryMatcher() {
        if (expiry == null) {
            return null;
        }
        Matcher matcher = EXPIRY.matcher(expiry);
        return matcher.matches() ? matcher : null;
    }

    private static int month(Matcher matcher) {
        return Integer.parseInt(matcher.group(1));
    }

    private static int year(Matcher matcher) {
        String year = matcher.group(2);
        return year.length() == 2 ? 2000 + Integer.parseInt(year) : Integer.parseInt(year);
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email == null ? null : email.trim();
    }

    public String getCardNumber() {
        return cardNumber;
    }

    public void setCardNumber(String cardNumber) {
        this.cardNumber = cardNumber;
    }

    public String getExpiry() {
        return expiry;
    }

    public void setExpiry(String expiry) {
        this.expiry = expiry;
    }

    public String getCvc() {
        return cvc;
    }

    public void setCvc(String cvc) {
        this.cvc = cvc == null ? null : cvc.trim();
    }

    public String getHolderName() {
        return holderName;
    }

    public void setHolderName(String holderName) {
        this.holderName = holderName == null ? null : holderName.trim();
    }
}
