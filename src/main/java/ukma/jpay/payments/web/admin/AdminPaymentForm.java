package ukma.jpay.payments.web.admin;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

/** A payment an administrator creates by hand: the same fields a merchant's server sends to the API. */
public class AdminPaymentForm {

    @NotNull(message = "Choose a merchant.")
    private UUID merchantId;

    @NotNull(message = "Enter an amount.")
    @DecimalMin(value = "0.01", message = "must be at least 0.01")
    @Digits(integer = 12, fraction = 2, message = "can have up to 12 digits and 2 after the point")
    private BigDecimal amount;

    @NotBlank(message = "Choose a currency.")
    @Pattern(regexp = "^[A-Z]{3}$", message = "must contain three uppercase letters")
    private String currency;

    @Size(max = 64)
    private String merchantReference;

    public UUID getMerchantId() {
        return merchantId;
    }

    public void setMerchantId(UUID merchantId) {
        this.merchantId = merchantId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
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
        this.merchantReference = merchantReference;
    }
}
