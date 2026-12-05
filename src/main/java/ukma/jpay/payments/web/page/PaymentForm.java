package ukma.jpay.payments.web.page;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The "New payment" form. The amount is kept as text so a typo shows a readable message
 * instead of a conversion error; {@link #amountValue()} turns it into a number once it is valid.
 */
public class PaymentForm {

    @NotNull(message = "Choose a merchant")
    private UUID merchantId;

    @NotBlank(message = "Enter an amount")
    @Pattern(regexp = "^\\d{1,12}(\\.\\d{1,2})?$", message = "Enter an amount like 1250 or 1250.50")
    @DecimalMin(value = "0.01", message = "The smallest amount is 0.01")
    private String amount;

    @NotBlank(message = "Choose a currency")
    @Pattern(regexp = "^[A-Z]{3}$", message = "Choose a currency")
    private String currency;

    @Size(max = 64, message = "Keep the reference under 64 characters")
    private String merchantReference;

    public UUID getMerchantId() {
        return merchantId;
    }

    public void setMerchantId(UUID merchantId) {
        this.merchantId = merchantId;
    }

    public String getAmount() {
        return amount;
    }

    /** Accepts "1 250,50" as well as "1250.50": spaces are dropped and a decimal comma becomes a dot. */
    public void setAmount(String amount) {
        this.amount = amount == null ? null : amount.replaceAll("[\\s\\u00A0]", "").replace(',', '.');
    }

    public BigDecimal amountValue() {
        return new BigDecimal(amount);
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public String getMerchantReference() {
        return merchantReference;
    }

    public void setMerchantReference(String merchantReference) {
        this.merchantReference = merchantReference == null || merchantReference.isBlank()
                ? null : merchantReference.trim();
    }
}
