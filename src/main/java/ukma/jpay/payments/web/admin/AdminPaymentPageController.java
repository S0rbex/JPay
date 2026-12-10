package ukma.jpay.payments.web.admin;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ukma.jpay.payments.domain.Payment;
import ukma.jpay.payments.domain.PaymentAttempt;
import ukma.jpay.payments.error.AttemptNotFoundException;
import ukma.jpay.payments.error.MerchantNotFoundException;
import ukma.jpay.payments.error.PaymentNotDeletableException;
import ukma.jpay.payments.error.PaymentNotFoundException;
import ukma.jpay.payments.error.PaymentSettledException;
import ukma.jpay.payments.error.ProviderNotFoundException;
import ukma.jpay.payments.error.ProviderRejectedException;
import ukma.jpay.payments.error.ProviderTimeoutException;
import ukma.jpay.payments.error.ProviderUnavailableException;
import ukma.jpay.payments.error.UnsupportedCurrencyException;
import ukma.jpay.payments.persistence.AttemptResult;
import ukma.jpay.payments.service.MerchantService;
import ukma.jpay.payments.service.PaymentAttemptService;
import ukma.jpay.payments.service.PaymentService;
import ukma.jpay.payments.service.ProviderCatalog;
import ukma.jpay.payments.web.page.PageUi;
import ukma.jpay.payments.web.page.PaymentCardActions;
import ukma.jpay.payments.web.page.PaymentLog;

import java.beans.PropertyEditorSupport;
import java.math.BigDecimal;
import java.security.Principal;
import java.util.Locale;
import java.util.UUID;

/**
 * Payments in the admin panel: the same log and card as the operator's, plus what only administrators do with a
 * payment: create one by hand, refund it, and correct it while it's still open. A payment that has ended
 * (succeeded, failed or refunded) keeps its history as the provider reported it; the services refuse changes.
 */
@Controller
@RequestMapping("/admin/payments")
@PreAuthorize("hasRole('ADMIN')")
public class AdminPaymentPageController {

    static final String BASE = "/admin/payments";
    private static final String ENDED =
            "This payment has ended, so its history can't be changed. Nothing was changed.";
    private static final int MAX_REFERENCE_LENGTH = 64;

    private final PaymentLog log;
    private final PaymentCardActions actions;
    private final PaymentService paymentService;
    private final PaymentAttemptService attemptService;
    private final MerchantService merchantService;
    private final ProviderCatalog catalog;
    private final PageUi ui;

    public AdminPaymentPageController(PaymentLog log, PaymentCardActions actions, PaymentService paymentService,
                                      PaymentAttemptService attemptService, MerchantService merchantService,
                                      ProviderCatalog catalog, PageUi ui) {
        this.log = log;
        this.actions = actions;
        this.paymentService = paymentService;
        this.attemptService = attemptService;
        this.merchantService = merchantService;
        this.catalog = catalog;
        this.ui = ui;
    }

    // ---------- Log and card ----------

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
        // For the corrections: which providers an attempt can be recorded for, and the results it can have.
        model.addAttribute("providers", catalog.providers());
        model.addAttribute("attemptResults", AttemptResult.values());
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

    // ---------- New payment ----------

    /**
     * Reads an amount the way people write it: JPay's own "1 250.00" (spaces between thousands) and a decimal comma
     * ("12,50") both work. Anything else is a type mismatch, which the form shows as "Enter an amount like 12.50."
     */
    @InitBinder("adminPaymentForm")
    void readAmountsLeniently(WebDataBinder binder) {
        binder.registerCustomEditor(BigDecimal.class, new PropertyEditorSupport() {
            @Override
            public void setAsText(String text) {
                String plain = text == null ? "" : text.replaceAll("[\\s\\u00A0\\u2009\\u202F]", "").replace(',', '.');
                setValue(plain.isEmpty() ? null : new BigDecimal(plain));
            }
        });
    }

    @GetMapping("/new")
    public String createForm(@RequestParam(name = "merchant", required = false) UUID merchantId, Model model) {
        AdminPaymentForm form = new AdminPaymentForm();
        form.setMerchantId(merchantId);
        model.addAttribute("adminPaymentForm", form);
        return newPaymentPage(model);
    }

    /** Creates a payment the way a merchant's server would through the API: JPay sends it to a provider at once. */
    @PostMapping
    public String create(@Valid @ModelAttribute("adminPaymentForm") AdminPaymentForm form,
                         BindingResult bindingResult, Model model, RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return newPaymentPage(model);
        }
        try {
            Payment payment = paymentService.create(form.getMerchantId(), form.getAmount(), form.getCurrency(),
                    blankToNull(form.getMerchantReference()));
            String provider = catalog.names().getOrDefault(payment.providerId(), payment.providerId());
            redirectAttributes.addFlashAttribute("message", "Payment created and sent to " + provider
                    + ". It stays processing until " + provider + " answers.");
            return card(payment.id());
        } catch (MerchantNotFoundException exception) {
            bindingResult.rejectValue("merchantId", "missing", "There's no such merchant any more.");
        } catch (UnsupportedCurrencyException exception) {
            bindingResult.rejectValue("currency", "unsupported",
                    "None of this merchant's providers accepts " + form.getCurrency() + ".");
        } catch (ProviderRejectedException | ProviderTimeoutException | ProviderUnavailableException exception) {
            bindingResult.reject("provider",
                    "The provider didn't take the payment, so nothing was created. Try again in a minute.");
        }
        return newPaymentPage(model);
    }

    private String newPaymentPage(Model model) {
        model.addAttribute("merchants", merchantService.list());
        model.addAttribute("currencyOptions", catalog.currencyOptions());
        return "admin/payments/new";
    }

    // ---------- Corrections while the payment is open ----------

    @PostMapping("/{paymentId}/reference")
    public String changeReference(@PathVariable UUID paymentId,
                                  @RequestParam(required = false) String merchantReference,
                                  RedirectAttributes redirectAttributes) {
        String reference = blankToNull(merchantReference);
        if (reference != null && reference.length() > MAX_REFERENCE_LENGTH) {
            redirectAttributes.addFlashAttribute("error",
                    "An order number can be up to 64 characters. Nothing was changed.");
            return card(paymentId);
        }
        try {
            paymentService.updateReference(paymentId, reference);
            redirectAttributes.addFlashAttribute("message", "Order number saved.");
        } catch (PaymentNotFoundException exception) {
            throw notFound();
        } catch (PaymentSettledException exception) {
            redirectAttributes.addFlashAttribute("error", ENDED);
        }
        return card(paymentId);
    }

    @PostMapping("/{paymentId}/attempts")
    public String addAttempt(@PathVariable UUID paymentId,
                             @RequestParam(required = false) String providerId,
                             @RequestParam(required = false) String result,
                             RedirectAttributes redirectAttributes) {
        AttemptResult parsed = parseResult(result);
        if (parsed == null) {
            redirectAttributes.addFlashAttribute("error", unknownResult());
            return card(paymentId);
        }
        try {
            PaymentAttempt attempt = attemptService.create(paymentId, providerId == null ? "" : providerId, parsed);
            redirectAttributes.addFlashAttribute("message", "Attempt #" + attempt.attemptNumber() + " added.");
        } catch (PaymentNotFoundException exception) {
            throw notFound();
        } catch (PaymentSettledException exception) {
            redirectAttributes.addFlashAttribute("error", ENDED);
        } catch (ProviderNotFoundException exception) {
            redirectAttributes.addFlashAttribute("error", "There's no provider with that id. Nothing was changed.");
        }
        return card(paymentId);
    }

    @PostMapping("/{paymentId}/attempts/{attemptId}")
    public String changeAttempt(@PathVariable UUID paymentId, @PathVariable UUID attemptId,
                                @RequestParam(required = false) String result,
                                RedirectAttributes redirectAttributes) {
        AttemptResult parsed = parseResult(result);
        if (parsed == null) {
            redirectAttributes.addFlashAttribute("error", unknownResult());
            return card(paymentId);
        }
        try {
            PaymentAttempt attempt = attemptService.updateResult(paymentId, attemptId, parsed);
            redirectAttributes.addFlashAttribute("message", "Attempt #" + attempt.attemptNumber() + " is now "
                    + parsed.name().toLowerCase(Locale.ROOT) + ".");
        } catch (PaymentNotFoundException | AttemptNotFoundException exception) {
            throw notFound();
        } catch (PaymentSettledException exception) {
            redirectAttributes.addFlashAttribute("error", ENDED);
        }
        return card(paymentId);
    }

    @PostMapping("/{paymentId}/attempts/{attemptId}/delete")
    public String deleteAttempt(@PathVariable UUID paymentId, @PathVariable UUID attemptId,
                                RedirectAttributes redirectAttributes) {
        try {
            int number = attemptService.get(paymentId, attemptId).attemptNumber();
            attemptService.delete(paymentId, attemptId);
            redirectAttributes.addFlashAttribute("message", "Attempt #" + number + " deleted.");
        } catch (PaymentNotFoundException | AttemptNotFoundException exception) {
            throw notFound();
        } catch (PaymentSettledException exception) {
            redirectAttributes.addFlashAttribute("error", ENDED);
        }
        return card(paymentId);
    }

    // ---------- Delete a failed payment ----------

    @PostMapping("/{paymentId}/delete")
    public String delete(@PathVariable UUID paymentId, RedirectAttributes redirectAttributes) {
        try {
            Payment payment = paymentService.get(paymentId);
            paymentService.delete(paymentId);
            redirectAttributes.addFlashAttribute("message", "Deleted the failed payment of "
                    + ui.amount(payment.amount()) + " " + payment.currency() + ".");
            return "redirect:" + BASE;
        } catch (PaymentNotFoundException exception) {
            throw notFound();
        } catch (PaymentNotDeletableException exception) {
            redirectAttributes.addFlashAttribute("error", "Only a failed payment can be deleted. Nothing was changed.");
            return card(paymentId);
        }
    }

    private static AttemptResult parseResult(String result) {
        if (result == null) {
            return null;
        }
        try {
            return AttemptResult.valueOf(result.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    private static String unknownResult() {
        return "Choose a result: submitted, succeeded or failed. Nothing was changed.";
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private static String card(UUID paymentId) {
        return "redirect:" + BASE + "/" + paymentId;
    }
}
