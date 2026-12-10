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
import ukma.jpay.payments.domain.ResolutionOutcome;
import ukma.jpay.payments.domain.TransactionStatus;
import ukma.jpay.payments.error.InvalidStateTransitionException;
import ukma.jpay.payments.error.MerchantNotFoundException;
import ukma.jpay.payments.error.PaymentNotFoundException;
import ukma.jpay.payments.error.PaymentNotProcessingException;
import ukma.jpay.payments.service.CheckoutService;
import ukma.jpay.payments.service.MerchantService;
import ukma.jpay.payments.service.PaymentService;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The payments log. Payments come from buyers on the hosted checkout page (or a merchant's server through the
 * API); staff read them here: which merchant, which buyer, which card, which provider and how it ended.
 * Two actions: any staff member resolves a payment stuck at its provider, and an administrator refunds one.
 */
@Controller
@RequestMapping("/payments")
public class PaymentPageController {

    /** The "Needs attention" filter's value of the {@code status} parameter. */
    static final String ATTENTION = "attention";

    private final PaymentService paymentService;
    private final MerchantService merchantService;
    private final CheckoutService checkoutService;
    private final ProviderCatalog catalog;
    private final PageUi ui;
    /** The demo casino's address ({@code jpay.demo-casino.url}), or null when there is none. */
    private final String casinoUrl;
    /**
     * How long a payment may wait for its provider before it needs attention: the same threshold the stale
     * payment monitor warns about in the logs.
     */
    private final Duration stuckAfter;

    public PaymentPageController(PaymentService paymentService, MerchantService merchantService,
                                 CheckoutService checkoutService, ProviderCatalog catalog, PageUi ui,
                                 @Value("${jpay.demo-casino.url:}") String casinoUrl,
                                 @Value("${jpay.scheduling.stale-monitor.threshold:PT30M}") Duration stuckAfter) {
        this.paymentService = paymentService;
        this.merchantService = merchantService;
        this.checkoutService = checkoutService;
        this.catalog = catalog;
        this.ui = ui;
        this.casinoUrl = casinoUrl.isBlank() ? null : casinoUrl.strip();
        this.stuckAfter = stuckAfter;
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
        boolean attentionOnly = filter == null && ATTENTION.equalsIgnoreCase(status);
        Instant now = Instant.now();
        // Processing longer than usual: the provider's answer probably got lost, and someone should check.
        Map<UUID, Duration> stuck = new LinkedHashMap<>();
        all.forEach(details -> stuckFor(details.payment(), now).ifPresent(waited ->
                stuck.put(details.payment().id(), waited)));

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

        List<PaymentDetails> shown;
        if (attentionOnly) {
            // Longest-waiting first: that's the one to look at next.
            shown = all.stream().filter(details -> stuck.containsKey(details.payment().id()))
                    .sorted(Comparator.comparing((PaymentDetails details) -> details.payment().createdAt()))
                    .toList();
        } else if (filter != null) {
            shown = all.stream().filter(details -> details.payment().status() == filter).toList();
        } else {
            shown = all;
        }
        Map<UUID, CheckoutSession> checkouts = checkoutService.findByPaymentIds(
                all.stream().map(details -> details.payment().id()).toList());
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
        model.addAttribute("attentionOnly", attentionOnly);
        model.addAttribute("filtered", filter != null || attentionOnly);
        model.addAttribute("stuck", stuck);
        model.addAttribute("stuckCount", stuck.size());
        model.addAttribute("stuckAfter", ui.duration(stuckAfter));
        model.addAttribute("statusParam",
                attentionOnly ? ATTENTION : filter == null ? null : filter.name().toLowerCase(Locale.ROOT));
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
        Duration waited = Duration.between(payment.createdAt(), Instant.now());
        model.addAttribute("waited", ui.duration(waited));
        model.addAttribute("stuck", stuckFor(payment, Instant.now()).isPresent());
        model.addAttribute("stuckAfter", ui.duration(stuckAfter));
        return "payments/detail";
    }

    /** How long the payment has waited for its provider, if that's longer than it should. */
    private Optional<Duration> stuckFor(Payment payment, Instant now) {
        if (payment.status() != TransactionStatus.PROCESSING) {
            return Optional.empty();
        }
        Duration waited = Duration.between(payment.createdAt(), now);
        return waited.compareTo(stuckAfter) > 0 ? Optional.of(waited) : Optional.empty();
    }

    /**
     * How the payment was routed: the merchant's providers in priority order, each marked as
     * {@code skipped} (came first but doesn't take the currency), {@code down} (takes the currency but didn't
     * answer, so JPay moved on), {@code chosen}, {@code spare} (comes after the chosen one, so it wasn't needed), or
     * {@code unfit} (comes after the chosen one but doesn't take the currency, so it couldn't have helped).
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
                state = currencies.contains(payment.currency()) ? "spare" : "unfit";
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
