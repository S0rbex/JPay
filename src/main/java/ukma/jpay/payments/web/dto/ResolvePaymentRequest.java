package ukma.jpay.payments.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import ukma.jpay.payments.domain.ResolutionOutcome;

/**
 * What the provider said about a stuck payment.
 *
 * @param outcome {@code SUCCEEDED} or {@code FAILED}
 * @param note    how staff know, e.g. "Stripe support ticket 4411: paid on their side"
 */
public record ResolvePaymentRequest(
        @NotNull ResolutionOutcome outcome,
        @NotBlank @Size(max = 150) String note) {
}
