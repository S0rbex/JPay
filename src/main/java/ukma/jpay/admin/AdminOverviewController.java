package ukma.jpay.admin;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import ukma.jpay.audit.AuditTrail;
import ukma.jpay.payments.domain.Merchant;
import ukma.jpay.payments.domain.PaymentDetails;
import ukma.jpay.payments.domain.PaymentProvider;
import ukma.jpay.payments.service.MerchantService;
import ukma.jpay.payments.service.PaymentService;
import ukma.jpay.payments.service.ProviderCatalog;
import ukma.jpay.scheduling.JobStatus;
import ukma.jpay.scheduling.ProviderHealth;
import ukma.jpay.scheduling.SchedulingStatus;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The admin panel's first page: how JPay is doing right now. Which merchants route through which providers and how
 * those providers answered in the last hour, which payments wait for someone, what the background jobs did, and
 * the latest changes from the audit log.
 */
@Controller
@RequestMapping("/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminOverviewController {

    /** Stuck payments listed under "Needs you"; the rest are one click away in the payments log. */
    static final int STUCK_SHOWN = 3;
    /** Audit records under "Latest changes". */
    static final int CHANGES_SHOWN = 6;

    private final MerchantService merchantService;
    private final PaymentService paymentService;
    private final ProviderCatalog catalog;
    private final SchedulingStatus scheduling;
    private final AuditTrail auditTrail;
    private final Duration stuckAfter;

    public AdminOverviewController(MerchantService merchantService, PaymentService paymentService,
                                   ProviderCatalog catalog, SchedulingStatus scheduling, AuditTrail auditTrail,
                                   @Value("${jpay.scheduling.stale-monitor.threshold:PT30M}") Duration stuckAfter) {
        this.merchantService = merchantService;
        this.paymentService = paymentService;
        this.catalog = catalog;
        this.scheduling = scheduling;
        this.auditTrail = auditTrail;
        this.stuckAfter = stuckAfter;
    }

    @GetMapping
    public String overview(Model model) {
        Instant now = Instant.now();
        List<Merchant> merchants = merchantService.list().stream()
                .sorted(Comparator.comparing(Merchant::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
        Map<String, List<String>> currencies = catalog.currenciesByProvider();
        // Providers JPay has code for, in the order it tries them; a provider row without code never gets payments.
        List<PaymentProvider> connected = catalog.providers().stream()
                .filter(provider -> !currencies.getOrDefault(provider.id(), List.of()).isEmpty())
                .toList();
        Set<String> used = merchants.stream().flatMap(m -> m.providerIds().stream()).collect(Collectors.toSet());

        Map<String, ProviderHealth> health = scheduling.latestHealth(now).stream()
                .collect(Collectors.toMap(ProviderHealth::providerId, Function.identity()));
        List<ProviderHealth> connectedHealth = connected.stream()
                .map(provider -> health.get(provider.id()))
                .filter(Objects::nonNull)
                .toList();

        List<StuckPayment> stuck = paymentService.list().stream()
                .flatMap(details -> details.payment().stuckFor(now, stuckAfter).stream()
                        .map(waited -> new StuckPayment(details, waited)))
                .sorted(Comparator.comparing(StuckPayment::waited).reversed())
                .toList();

        List<JobStatus> jobs = scheduling.jobs(now);

        model.addAttribute("merchants", merchants);
        model.addAttribute("routedProviders", catalog.inRoutingOrder(used));
        model.addAttribute("routeMap", RouteMap.of(merchants, connected));
        model.addAttribute("currencies", currencies);
        model.addAttribute("providerNames", catalog.names());
        model.addAttribute("health", health);
        model.addAttribute("hasHealth", !connectedHealth.isEmpty());
        model.addAttribute("healthAttempts", connectedHealth.stream().mapToLong(ProviderHealth::attempts).sum());
        model.addAttribute("healthFailed", connectedHealth.stream().mapToLong(ProviderHealth::failed).sum());
        model.addAttribute("connectedHealth", connectedHealth);
        model.addAttribute("stuck", stuck.stream().limit(STUCK_SHOWN).toList());
        model.addAttribute("stuckCount", stuck.size());
        model.addAttribute("stuckAfter", stuckAfter);
        model.addAttribute("jobs", jobs);
        model.addAttribute("jobSchedules", schedules(jobs));
        model.addAttribute("dailySummary", scheduling.latestDailySummary().orElse(null));
        model.addAttribute("retryQueueSize", scheduling.retryQueueSize());
        model.addAttribute("recentChanges", auditTrail.recent(CHANGES_SHOWN));
        return "admin/overview";
    }

    /** For jobs at a fixed rate: "Every 30 s" or "Every 5 min", keyed by job. */
    private static Map<String, String> schedules(List<JobStatus> jobs) {
        Map<String, String> schedules = new LinkedHashMap<>();
        jobs.stream().filter(job -> job.every() != null).forEach(job -> schedules.put(job.key(),
                job.every().toSeconds() < 60
                        ? "Every " + job.every().toSeconds() + " s"
                        : "Every " + job.every().toMinutes() + " min"));
        return schedules;
    }

    /** A payment that has waited for its provider longer than it should, and for how long. */
    public record StuckPayment(PaymentDetails details, Duration waited) {
    }
}
