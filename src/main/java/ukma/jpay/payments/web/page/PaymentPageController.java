package ukma.jpay.payments.web.page;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ukma.jpay.payments.domain.Payment;
import ukma.jpay.payments.domain.ResolutionOutcome;
import ukma.jpay.payments.error.InvalidStateTransitionException;
import ukma.jpay.payments.error.PaymentNotFoundException;
import ukma.jpay.payments.error.PaymentNotProcessingException;
import ukma.jpay.payments.service.PaymentService;

import java.security.Principal;
import java.util.Locale;
import java.util.UUID;

/**
 * The payments log. Payments come from buyers on the hosted checkout page (or a merchant's server through the
 * API); staff read them here: which merchant, which buyer, which card, which provider and how it ended.
 * One action: any staff member resolves a payment stuck at its provider. Refunds and corrections are in the
 * admin panel ({@code /admin/payments}).
 */
@Controller
@RequestMapping("/payments")
public class PaymentPageController {

    private static final String BASE = "/payments";

    private final PaymentService paymentService;
    private final PaymentLog log;
    private final PageUi ui;

    public PaymentPageController(PaymentService paymentService, PaymentLog log, PageUi ui) {
        this.paymentService = paymentService;
        this.log = log;
        this.ui = ui;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(name = "merchant", required = false) UUID merchantId,
                       Model model) {
        log.fillList(model, status, merchantId, BASE);
        return "payments/list";
    }

    @GetMapping("/{paymentId}")
    public String detail(@PathVariable UUID paymentId, Model model) {
        log.fillDetail(model, paymentId, BASE);
        return "payments/detail";
    }

    // ---------- Resolve a stuck payment ----------

    /**
     * Records what the provider said about a payment stuck in Processing: staff checked the provider's dashboard
     * (or asked its support) because the provider's own notification never came.
     */
    @PostMapping("/{paymentId}/resolve")
    @PreAuthorize("hasRole('OPERATOR')")
    public String resolve(@PathVariable UUID paymentId,
                          @RequestParam(required = false) String outcome,
                          @RequestParam(required = false) String note,
                          Principal principal,
                          RedirectAttributes redirectAttributes) {
        ResolutionOutcome parsed = parseOutcome(outcome);
        if (parsed == null) {
            redirectAttributes.addFlashAttribute("error", "Choose what the provider said: paid or failed.");
            return "redirect:/payments/" + paymentId;
        }
        if (note == null || note.isBlank()) {
            redirectAttributes.addFlashAttribute("error",
                    "Write down how you know, for example the provider's ticket number. Nothing was changed.");
            return "redirect:/payments/" + paymentId;
        }
        try {
            paymentService.resolve(paymentId, parsed, note.strip(), principal.getName());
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
        return "redirect:/payments/" + paymentId;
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

    // ---------- Refund ----------

    @PostMapping("/{paymentId}/refund")
    @PreAuthorize("hasRole('ADMIN')")
    public String refund(@PathVariable UUID paymentId, RedirectAttributes redirectAttributes) {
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
        return "redirect:/payments/" + paymentId;
    }
}
