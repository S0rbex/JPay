package ukma.jpay.payments.web.admin;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ukma.jpay.payments.web.page.PaymentCardActions;
import ukma.jpay.payments.web.page.PaymentLog;

import java.security.Principal;
import java.util.UUID;

/**
 * Payments in the admin panel: the same log and card as the operator's, plus what only administrators do with a
 * payment: refund it, and correct it while it's still open.
 */
@Controller
@RequestMapping("/admin/payments")
@PreAuthorize("hasRole('ADMIN')")
public class AdminPaymentPageController {

    static final String BASE = "/admin/payments";

    private final PaymentLog log;
    private final PaymentCardActions actions;

    public AdminPaymentPageController(PaymentLog log, PaymentCardActions actions) {
        this.log = log;
        this.actions = actions;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(name = "merchant", required = false) UUID merchantId,
                       Model model) {
        log.fillList(model, status, merchantId, BASE);
        return "admin/payments/list";
    }

    @GetMapping("/{paymentId}")
    public String detail(@PathVariable UUID paymentId, Model model) {
        log.fillDetail(model, paymentId, BASE);
        return "admin/payments/detail";
    }

    @PostMapping("/{paymentId}/resolve")
    public String resolve(@PathVariable UUID paymentId,
                          @RequestParam(required = false) String outcome,
                          @RequestParam(required = false) String note,
                          Principal principal,
                          RedirectAttributes redirectAttributes) {
        actions.resolve(paymentId, outcome, note, principal.getName(), redirectAttributes);
        return card(paymentId);
    }

    @PostMapping("/{paymentId}/refund")
    public String refund(@PathVariable UUID paymentId, RedirectAttributes redirectAttributes) {
        actions.refund(paymentId, redirectAttributes);
        return card(paymentId);
    }

    private static String card(UUID paymentId) {
        return "redirect:" + BASE + "/" + paymentId;
    }
}
