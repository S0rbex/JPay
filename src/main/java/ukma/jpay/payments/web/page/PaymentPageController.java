package ukma.jpay.payments.web.page;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ukma.jpay.common.error.BusinessException;
import ukma.jpay.payments.domain.Merchant;
import ukma.jpay.payments.domain.Payment;
import ukma.jpay.payments.domain.PaymentDetails;
import ukma.jpay.payments.domain.PaymentProvider;
import ukma.jpay.payments.domain.TransactionStatus;
import ukma.jpay.payments.error.InvalidStateTransitionException;
import ukma.jpay.payments.error.MerchantNotFoundException;
import ukma.jpay.payments.error.PaymentNotFoundException;
import ukma.jpay.payments.error.UnsupportedCurrencyException;
import ukma.jpay.payments.service.MerchantService;
import ukma.jpay.payments.service.PaymentService;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Payment pages: the list with a status filter, one payment's story (status, route, attempts),
 * the "New payment" form, and an admin-only panel that plays the provider's part in the demo.
 */
@Controller
@RequestMapping("/payments")
public class PaymentPageController {

    /** Results a provider can report; the demo panel offers the ones the current status allows. */
    private static final List<TransactionStatus> PROVIDER_RESULTS =
            List.of(TransactionStatus.SUCCEEDED, TransactionStatus.FAILED, TransactionStatus.REFUNDED);

    private final PaymentService paymentService;
    private final MerchantService merchantService;
    private final ProviderCatalog catalog;
    private final PageUi ui;

    public PaymentPageController(PaymentService paymentService, MerchantService merchantService,
                                 ProviderCatalog catalog, PageUi ui) {
        this.paymentService = paymentService;
        this.merchantService = merchantService;
        this.catalog = catalog;
        this.ui = ui;
    }

    @ModelAttribute("providerNames")
    public Map<String, String> providerNames() {
        return catalog.names();
    }

    // ---------- List ----------

    @GetMapping
    public String list(@RequestParam(required = false) String status, Model model) {
        List<PaymentDetails> all = paymentService.list().stream()
                .sorted(Comparator.comparing((PaymentDetails details) -> details.payment().createdAt()).reversed())
                .toList();
        TransactionStatus filter = parseStatus(status);

        Map<TransactionStatus, Long> counts = new EnumMap<>(TransactionStatus.class);
        for (TransactionStatus value : TransactionStatus.values()) {
            counts.put(value, 0L);
        }
        all.forEach(details -> counts.merge(details.payment().status(), 1L, Long::sum));

        // Money that actually went through, per currency: the one total that means something across currencies.
        Map<String, BigDecimal> succeededTotals = new TreeMap<>();
        all.stream()
                .map(PaymentDetails::payment)
                .filter(payment -> payment.status() == TransactionStatus.SUCCEEDED)
                .forEach(payment -> succeededTotals.merge(payment.currency(), payment.amount(), BigDecimal::add));

        model.addAttribute("payments", filter == null ? all
                : all.stream().filter(details -> details.payment().status() == filter).toList());
        model.addAttribute("totalCount", all.size());
        model.addAttribute("counts", counts);
        model.addAttribute("succeededCount", counts.get(TransactionStatus.SUCCEEDED));
        model.addAttribute("processingCount", counts.get(TransactionStatus.PROCESSING));
        model.addAttribute("statuses", TransactionStatus.values());
        model.addAttribute("activeStatus", filter);
        model.addAttribute("succeededTotals", succeededTotals);
        model.addAttribute("hasMerchants", !merchantService.list().isEmpty());
        return "payments/list";
    }

    // ---------- New payment ----------

    @GetMapping("/new")
    @PreAuthorize("hasRole('OPERATOR')")
    public String createForm(@RequestParam(name = "merchant", required = false) UUID merchantId, Model model) {
        List<Merchant> merchants = merchantService.list();
        PaymentForm form = new PaymentForm();
        merchants.stream()
                .filter(merchant -> merchant.id().equals(merchantId) || merchants.size() == 1)
                .findFirst()
                .ifPresent(merchant -> {
                    form.setMerchantId(merchant.id());
                    form.setCurrency(merchant.defaultCurrency());
                });
        model.addAttribute("paymentForm", form);
        return formView(model);
    }

    @PostMapping
    @PreAuthorize("hasRole('OPERATOR')")
    public String create(@Valid @ModelAttribute("paymentForm") PaymentForm form,
                         BindingResult bindingResult,
                         Model model,
                         RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            return formView(model);
        }
        Payment payment;
        try {
            payment = paymentService.create(form.getMerchantId(), form.amountValue(),
                    form.getCurrency(), form.getMerchantReference());
        } catch (UnsupportedCurrencyException exception) {
            bindingResult.rejectValue("currency", "unsupported",
                    "None of this merchant's providers accept " + form.getCurrency()
                            + ". Pick another currency or add a provider that accepts it.");
            return formView(model);
        } catch (MerchantNotFoundException exception) {
            bindingResult.rejectValue("merchantId", "missing", "This merchant no longer exists. Choose another one.");
            return formView(model);
        } catch (BusinessException exception) {
            bindingResult.reject("provider", "The provider didn't take the payment: " + exception.getMessage());
            return formView(model);
        }
        redirectAttributes.addFlashAttribute("message",
                "Payment created. Waiting for " + catalog.names().getOrDefault(payment.providerId(),
                        payment.providerId()) + " to confirm it.");
        return "redirect:/payments/" + payment.id();
    }

    private String formView(Model model) {
        List<MerchantChoice> choices = merchantService.list().stream()
                .map(merchant -> new MerchantChoice(merchant, routeData(merchant),
                        catalog.inRoutingOrder(merchant.providerIds()).stream().map(PaymentProvider::name).toList()))
                .toList();
        model.addAttribute("merchantChoices", choices);
        model.addAttribute("currencyOptions", catalog.currencyOptions());
        return "payments/form";
    }

    /**
     * The merchant's providers in routing order with their currencies, for the live route preview:
     * {@code "Stripe=EUR USD;LiqPay=UAH USD"}.
     */
    private String routeData(Merchant merchant) {
        return catalog.inRoutingOrder(merchant.providerIds()).stream()
                .map(provider -> provider.name() + "=" + String.join(" ", catalog.currenciesOf(provider.id())))
                .collect(Collectors.joining(";"));
    }

    /** A merchant on the form, with the data the route preview script reads. */
    public record MerchantChoice(Merchant merchant, String route, List<String> providerNames) {
    }

    // ---------- One payment ----------

    @GetMapping("/{paymentId}")
    public String detail(@PathVariable UUID paymentId, Model model) {
        PaymentDetails details = paymentService.list().stream()
                .filter(candidate -> candidate.payment().id().equals(paymentId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Payment payment = details.payment();

        model.addAttribute("details", details);
        model.addAttribute("payment", payment);
        // Thymeleaf evaluates fragment parameters in restricted mode, which forbids bean calls like @ui.shortId(...)
        // inside th:replace, so the page title is prepared here.
        model.addAttribute("pageTitle", "Payment " + ui.shortId(payment.id()));
        model.addAttribute("providerName",
                details.provider() != null ? details.provider().name() : payment.providerId());
        model.addAttribute("route", route(details));
        model.addAttribute("track", track(payment.status()));
        model.addAttribute("providerResults", PROVIDER_RESULTS.stream()
                .filter(payment.status()::canTransitionTo)
                .map(TransactionStatus::name)
                .toList());
        return "payments/detail";
    }

    /**
     * How the payment was routed: the merchant's providers in priority order, each marked as
     * {@code skipped} (came first but doesn't take the currency), {@code chosen}, or {@code spare}
     * (comes after the chosen one, so it wasn't needed).
     */
    private List<RouteStep> route(PaymentDetails details) {
        Payment payment = details.payment();
        List<PaymentProvider> providers = List.of();
        if (details.merchant() != null) {
            try {
                providers = catalog.inRoutingOrder(merchantService.get(details.merchant().id()).providerIds());
            } catch (MerchantNotFoundException exception) {
                // Merchant removed since; fall back to showing only the provider the payment went to.
            }
        }
        List<RouteStep> steps = new ArrayList<>();
        boolean chosenSeen = false;
        for (PaymentProvider provider : providers) {
            boolean chosen = provider.id().equals(payment.providerId());
            String state = chosen ? "chosen" : chosenSeen ? "spare" : "skipped";
            chosenSeen |= chosen;
            steps.add(new RouteStep(provider.id(), provider.name(), state, catalog.currenciesOf(provider.id())));
        }
        if (!chosenSeen) {
            // The merchant's providers changed after this payment; show at least where it went.
            steps.clear();
            steps.add(new RouteStep(payment.providerId(),
                    catalog.names().getOrDefault(payment.providerId(), payment.providerId()),
                    "chosen", catalog.currenciesOf(payment.providerId())));
        }
        return steps;
    }

    /**
     * The status track under the amount: where the payment has been, where it is, and what can come next.
     * States: {@code done}, {@code current}, {@code next}. A failed payment ends at "Failed"; a succeeded one
     * still shows "Refunded" as a possible next step.
     */
    static List<TrackStep> track(TransactionStatus status) {
        return switch (status) {
            case INITIATED -> List.of(
                    new TrackStep("Initiated", "current"),
                    new TrackStep("Processing", "next"),
                    new TrackStep("Succeeded or failed", "next"));
            case PROCESSING -> List.of(
                    new TrackStep("Initiated", "done"),
                    new TrackStep("Processing", "current"),
                    new TrackStep("Succeeded or failed", "next"));
            case SUCCEEDED -> List.of(
                    new TrackStep("Initiated", "done"),
                    new TrackStep("Processing", "done"),
                    new TrackStep("Succeeded", "current"),
                    new TrackStep("Refunded, if needed", "next"));
            case FAILED -> List.of(
                    new TrackStep("Initiated", "done"),
                    new TrackStep("Processing", "done"),
                    new TrackStep("Failed", "current"));
            case REFUNDED -> List.of(
                    new TrackStep("Initiated", "done"),
                    new TrackStep("Processing", "done"),
                    new TrackStep("Succeeded", "done"),
                    new TrackStep("Refunded", "current"));
        };
    }

    /** One step of the status track. */
    public record TrackStep(String label, String state) {
    }

    /** One provider on the payment's route. */
    public record RouteStep(String id, String name, String state, List<String> currencies) {
    }

    // ---------- Demo: play the provider ----------

    @PostMapping("/{paymentId}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public String reportResult(@PathVariable UUID paymentId,
                               @RequestParam TransactionStatus status,
                               RedirectAttributes redirectAttributes) {
        if (!PROVIDER_RESULTS.contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Payment payment;
        try {
            payment = paymentService.get(paymentId);
        } catch (PaymentNotFoundException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        try {
            // Same call the provider webhook makes, so the same state rules apply.
            paymentService.updateStatus(paymentId, payment.providerId(), status);
            redirectAttributes.addFlashAttribute("message", switch (status) {
                case SUCCEEDED -> "Marked as succeeded.";
                case FAILED -> "Marked as failed.";
                default -> "Payment refunded.";
            });
        } catch (InvalidStateTransitionException exception) {
            redirectAttributes.addFlashAttribute("error",
                    "This payment has already moved on. Its current status is shown below.");
        }
        return "redirect:/payments/" + paymentId;
    }

    private static TransactionStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return TransactionStatus.valueOf(status.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }
}
