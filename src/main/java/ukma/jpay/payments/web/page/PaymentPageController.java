package ukma.jpay.payments.web.page;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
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

    private final PaymentLog log;
    private final PaymentCardActions actions;

    public PaymentPageController(PaymentLog log, PaymentCardActions actions) {
        this.log = log;
        this.actions = actions;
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

    /** Records what the provider said about a payment stuck in Processing (any staff member). */
    @PostMapping("/{paymentId}/resolve")
    @PreAuthorize("hasRole('OPERATOR')")
    public String resolve(@PathVariable UUID paymentId,
                          @RequestParam(required = false) String outcome,
                          @RequestParam(required = false) String note,
                          Principal principal,
                          RedirectAttributes redirectAttributes) {
        actions.resolve(paymentId, outcome, note, principal.getName(), redirectAttributes);
        return "redirect:" + BASE + "/" + paymentId;
    }
}
