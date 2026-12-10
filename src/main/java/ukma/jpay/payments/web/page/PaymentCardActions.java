package ukma.jpay.payments.web.page;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ukma.jpay.payments.domain.Payment;
import ukma.jpay.payments.domain.ResolutionOutcome;
import ukma.jpay.payments.error.InvalidStateTransitionException;
import ukma.jpay.payments.error.PaymentNotFoundException;
import ukma.jpay.payments.error.PaymentNotProcessingException;
import ukma.jpay.payments.service.PaymentService;

import java.util.Locale;
import java.util.UUID;

/**
 * The actions on a payment's card, shared by the operator's card and the admin panel's: each does the change and
 * leaves one flash message saying what happened, or why nothing did.
 */
@Component
public class PaymentCardActions {

    private final PaymentService paymentService;
    private final PageUi ui;

    public PaymentCardActions(PaymentService paymentService, PageUi ui) {
        this.paymentService = paymentService;
        this.ui = ui;
    }

    /**
     * Records what the provider said about a payment stuck in Processing: staff checked the provider's dashboard
     * (or asked its support) because the provider's own notification never came.
     */
    public void resolve(UUID paymentId, String outcome, String note, String resolvedBy,
                        RedirectAttributes redirectAttributes) {
        ResolutionOutcome parsed = parseOutcome(outcome);
        if (parsed == null) {
            redirectAttributes.addFlashAttribute("error", "Choose what the provider said: paid or failed.");
            return;
        }
        if (note == null || note.isBlank()) {
            redirectAttributes.addFlashAttribute("error",
                    "Write down how you know, for example the provider's ticket number. Nothing was changed.");
            return;
        }
        try {
            paymentService.resolve(paymentId, parsed, note.strip(), resolvedBy);
            redirectAttributes.addFlashAttribute("message", parsed == ResolutionOutcome.SUCCEEDED
                    ? "Marked as paid. The merchant is told the money went through."
                    : "Marked as failed. The merchant is told the payment didn't go through.");
        } catch (PaymentNotFoundException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        } catch (PaymentNotProcessingException exception) {
            // The provider's notification (or a colleague) got there first; their answer stands.
            redirectAttributes.addFlashAttribute("error", "This payment isn't waiting for its provider any more: it's "
                    + exception.status().name().toLowerCase(Locale.ROOT) + " now. Nothing was changed.");
        }
    }

    /** Gives a succeeded payment's money back to the buyer (administrators only, in the admin panel). */
    public void refund(UUID paymentId, RedirectAttributes redirectAttributes) {
        try {
            Payment payment = paymentService.refund(paymentId);
            redirectAttributes.addFlashAttribute("message", "Refunded. " + ui.amount(payment.amount()) + " "
                    + payment.currency() + " goes back to the buyer's card.");
        } catch (PaymentNotFoundException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        } catch (InvalidStateTransitionException exception) {
            redirectAttributes.addFlashAttribute("error",
                    "Only a succeeded payment can be refunded. Its current status is shown below.");
        }
    }

    private static ResolutionOutcome parseOutcome(String outcome) {
        if (outcome == null) {
            return null;
        }
        try {
            return ResolutionOutcome.valueOf(outcome.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }
}
