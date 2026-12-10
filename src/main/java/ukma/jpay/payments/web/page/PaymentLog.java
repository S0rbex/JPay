package ukma.jpay.payments.web.page;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.web.server.ResponseStatusException;
import ukma.jpay.payments.domain.CheckoutSession;
import ukma.jpay.payments.domain.Merchant;
import ukma.jpay.payments.domain.Payment;
import ukma.jpay.payments.domain.PaymentDetails;
import ukma.jpay.payments.domain.PaymentDetails.AttemptSummary;
import ukma.jpay.payments.domain.PaymentProvider;
import ukma.jpay.payments.domain.TransactionStatus;
import ukma.jpay.payments.error.MerchantNotFoundException;
import ukma.jpay.payments.service.CheckoutService;
import ukma.jpay.payments.service.MerchantService;
import ukma.jpay.payments.service.PaymentService;
import ukma.jpay.payments.service.ProviderCatalog;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * What the payments log and a payment's card show, for both the operator's pages ({@code /payments}) and the
 * admin panel ({@code /admin/payments}). The two differ only in their actions and in {@code base}, the address
 * every link on the page starts with.
 */
@Component
public class PaymentLog {

    /** The "Needs attention" filter's value of the {@code status} parameter. */
    public static final String ATTENTION = "attention";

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

    public PaymentLog(PaymentService paymentService, MerchantService merchantService,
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

    /** How long a payment may wait for its provider before it counts as stuck. */
    public Duration stuckAfter() {
        return stuckAfter;
    }

    // ---------- List ----------

    /**
     * Fills the model for the payments log: the payments that match the filters, newest first (or, for
     * "Needs attention", the longest-waiting first), with everything the summary sentence and filters need.
     */
    public void fillList(Model model, String status, UUID merchantId, String base) {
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
        all.forEach(details -> details.payment().stuckFor(now, stuckAfter).ifPresent(waited ->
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
        model.addAttribute("base", base);
        model.addAttribute("providerNames", catalog.names());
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
    }

    // ---------- One payment ----------

    /**
     * Fills the model for one payment's card: the payment, its checkout, route, status track and how long it has
     * waited.
     *
     * @throws ResponseStatusException 404 when there's no such payment
     */
    public PaymentDetails fillDetail(Model model, UUID paymentId, String base) {
        PaymentDetails details = paymentService.list().stream()
                .filter(candidate -> candidate.payment().id().equals(paymentId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Payment payment = details.payment();
        CheckoutSession checkout = checkoutService.findByPaymentIds(List.of(paymentId)).get(paymentId);
        Instant now = Instant.now();

        model.addAttribute("base", base);
        model.addAttribute("providerNames", catalog.names());
        model.addAttribute("details", details);
        model.addAttribute("payment", payment);
        model.addAttribute("checkout", checkout);
        model.addAttribute("checkoutExpired", checkout != null && checkout.isExpired(now));
        // Thymeleaf evaluates fragment parameters in restricted mode, which forbids bean calls like @ui.shortId(...)
        // inside th:replace, so the page title is prepared here.
        model.addAttribute("pageTitle", "Payment " + ui.shortId(payment.id()));
        model.addAttribute("providerName",
                details.provider() != null ? details.provider().name() : payment.providerId());
        model.addAttribute("route", route(details));
        model.addAttribute("track", track(payment.status()));
        model.addAttribute("waited", ui.duration(Duration.between(payment.createdAt(), now)));
        model.addAttribute("stuck", payment.stuckFor(now, stuckAfter).isPresent());
        model.addAttribute("stuckAfter", ui.duration(stuckAfter));
        return details;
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
    public static List<TrackStep> track(TransactionStatus status) {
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

    /** One step of the status track. */
    public record TrackStep(String label, String state) {
    }

    /** One provider on the payment's route. */
    public record RouteStep(String id, String name, String state, List<String> currencies) {
    }
}
