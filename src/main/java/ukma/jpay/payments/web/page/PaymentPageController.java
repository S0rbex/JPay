package ukma.jpay.payments.web.page;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ukma.jpay.payments.domain.CheckoutSession;
import ukma.jpay.payments.domain.Merchant;
import ukma.jpay.payments.domain.Payment;
import ukma.jpay.payments.domain.PaymentDetails;
import ukma.jpay.payments.domain.PaymentDetails.AttemptSummary;
import ukma.jpay.payments.domain.PaymentProvider;
import ukma.jpay.payments.domain.TransactionStatus;
import ukma.jpay.payments.error.InvalidStateTransitionException;
import ukma.jpay.payments.error.MerchantNotFoundException;
import ukma.jpay.payments.error.PaymentNotFoundException;
import ukma.jpay.payments.service.CheckoutService;
import ukma.jpay.payments.service.MerchantService;
import ukma.jpay.payments.service.PaymentService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The payments log. Payments come from buyers on the hosted checkout page (or a merchant's server through the
 * API); staff read them here: which merchant, which buyer, which card, which provider and how it ended.
 * The only action is the administrator's refund.
 */
@Controller
@RequestMapping("/payments")
public class PaymentPageController {

    private final PaymentService paymentService;
    private final MerchantService merchantService;
    private final CheckoutService checkoutService;
    private final ProviderCatalog catalog;
    private final PageUi ui;
    /** The demo casino's address ({@code jpay.demo-casino.url}), or null when there is none. */
    private final String casinoUrl;

    public PaymentPageController(PaymentService paymentService, MerchantService merchantService,
                                 CheckoutService checkoutService, ProviderCatalog catalog, PageUi ui,
                                 @Value("${jpay.demo-casino.url:}") String casinoUrl) {
        this.paymentService = paymentService;
        this.merchantService = merchantService;
        this.checkoutService = checkoutService;
        this.catalog = catalog;
        this.ui = ui;
        this.casinoUrl = casinoUrl.isBlank() ? null : casinoUrl.strip();
    }

    @ModelAttribute("providerNames")
    public Map<String, String> providerNames() {
        return catalog.names();
    }

    // ---------- List ----------

    @GetMapping
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(name = "merchant", required = false) UUID merchantId,
                       Model model) {
        List<Merchant> merchants = merchantService.list();
        Merchant merchant = merchants.stream().filter(m -> m.id().equals(merchantId)).findFirst().orElse(null);
        List<PaymentDetails> all = paymentService.list().stream()
                .filter(details -> merchant == null
                        || (details.merchant() != null && details.merchant().id().equals(merchant.id())))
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

        List<PaymentDetails> shown = filter == null ? all
                : all.stream().filter(details -> details.payment().status() == filter).toList();
        Map<UUID, CheckoutSession> checkouts = checkoutService.findByPaymentIds(
                all.stream().map(details -> details.payment().id()).toList());
        Instant now = Instant.now();
        // Initiated payments whose checkout link still works: the buyer can still pay them.
        long waitingCount = all.stream()
                .filter(details -> details.payment().status() == TransactionStatus.INITIATED)
                .filter(details -> {
                    CheckoutSession checkout = checkouts.get(details.payment().id());
                    return checkout == null || checkout.isOpen(now);
                })
                .count();
        model.addAttribute("payments", shown);
        model.addAttribute("checkouts", checkouts);
        model.addAttribute("now", now);
        model.addAttribute("totalCount", all.size());
        model.addAttribute("counts", counts);
        model.addAttribute("succeededCount", counts.get(TransactionStatus.SUCCEEDED));
        model.addAttribute("processingCount", counts.get(TransactionStatus.PROCESSING));
        model.addAttribute("waitingCount", waitingCount);
        model.addAttribute("statuses", TransactionStatus.values());
        model.addAttribute("activeStatus", filter);
        model.addAttribute("statusParam", filter == null ? null : filter.name().toLowerCase(Locale.ROOT));
        model.addAttribute("succeededTotals", succeededTotals);
        model.addAttribute("merchants", merchants);
        model.addAttribute("activeMerchant", merchant);
        model.addAttribute("hasMerchants", !merchants.isEmpty());
        model.addAttribute("casinoUrl", casinoUrl);
        return "payments/list";
    }

    // ---------- One payment ----------

    @GetMapping("/{paymentId}")
    public String detail(@PathVariable UUID paymentId, Model model) {
        PaymentDetails details = paymentService.list().stream()
                .filter(candidate -> candidate.payment().id().equals(paymentId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Payment payment = details.payment();
        CheckoutSession checkout = checkoutService.findByPaymentIds(List.of(paymentId)).get(paymentId);

        model.addAttribute("details", details);
        model.addAttribute("payment", payment);
        model.addAttribute("checkout", checkout);
        model.addAttribute("checkoutExpired", checkout != null && checkout.isExpired(Instant.now()));
        // Thymeleaf evaluates fragment parameters in restricted mode, which forbids bean calls like @ui.shortId(...)
        // inside th:replace, so the page title is prepared here.
        model.addAttribute("pageTitle", "Payment " + ui.shortId(payment.id()));
        model.addAttribute("providerName",
                details.provider() != null ? details.provider().name() : payment.providerId());
        model.addAttribute("route", route(details));
        model.addAttribute("track", track(payment.status()));
        return "payments/detail";
    }

    /**
     * How the payment was routed: the merchant's providers in priority order, each marked as
     * {@code skipped} (came first but doesn't take the currency), {@code down} (takes the currency but didn't
     * answer, so JPay moved on), {@code chosen}, or {@code spare} (comes after the chosen one, so it wasn't needed).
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
            List<String> currencies = catalog.currenciesOf(provider.id());
            String state;
            if (chosen) {
                state = "chosen";
            } else if (chosenSeen) {
                state = "spare";
            } else if (currencies.contains(payment.currency()) && failedAt(details, provider.id())) {
                state = "down";
            } else {
                state = "skipped";
            }
            chosenSeen |= chosen;
            steps.add(new RouteStep(provider.id(), provider.name(), state, currencies));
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

    private static boolean failedAt(PaymentDetails details, String providerId) {
        return details.attempts().stream()
                .filter(attempt -> attempt.provider() != null && providerId.equals(attempt.provider().id()))
                .map(AttemptSummary::result)
                .anyMatch("FAILED"::equals);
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
