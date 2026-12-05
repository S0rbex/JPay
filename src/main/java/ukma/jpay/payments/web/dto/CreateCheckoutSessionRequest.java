package ukma.jpay.payments.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * What a merchant's server sends to open a checkout. The merchant comes from the API key, not the body,
 * so a shop can only charge for itself.
 *
 * @param description shown to the buyer on the checkout page ("500 chips (Stack)")
 * @param returnUrl   where the "Back to shop" button goes; JPay adds {@code payment_id} to it
 */
public record CreateCheckoutSessionRequest(
        @NotNull
        @DecimalMin(value = "0.01", message = "amount must be at least 0.01")
        @Digits(integer = 12, fraction = 2)
        BigDecimal amount,

        @NotBlank
        @Pattern(regexp = "^[A-Z]{3}$", message = "currency must contain three uppercase letters")
        String currency,

        @Size(max = 64)
        String merchantReference,

        @Size(max = 120)
        String description,

        @NotBlank
        @Size(max = 2048)
        @Pattern(regexp = "^https?://[^\\s]+$", message = "returnUrl must be an http or https address")
        String returnUrl) {
}
