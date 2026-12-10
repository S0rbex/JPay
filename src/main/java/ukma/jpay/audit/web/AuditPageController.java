package ukma.jpay.audit.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import ukma.jpay.audit.AuditActionLabels;
import ukma.jpay.audit.AuditEntry;
import ukma.jpay.audit.AuditFilter;
import ukma.jpay.audit.AuditTrail;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The audit log in the admin panel: every change made through JPay's services, who made it and how it ended.
 * Filters are plain query parameters, so a filtered view can be bookmarked.
 */
@Controller
@RequestMapping("/admin/audit")
@PreAuthorize("hasRole('ADMIN')")
public class AuditPageController {

    /** The {@code outcome} parameter's value for "failed only". */
    static final String FAILED = "failed";

    private final AuditTrail trail;
    private final Duration retention;

    public AuditPageController(AuditTrail trail,
                               @Value("${jpay.scheduling.audit-retention.max-age:P30D}") Duration retention) {
        this.trail = trail;
        this.retention = retention;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String action,
                       @RequestParam(name = "user", required = false) String username,
                       @RequestParam(required = false) String outcome,
                       @RequestParam(defaultValue = "0") int page,
                       Model model) {
        AuditFilter filter = new AuditFilter(action, username, FAILED.equalsIgnoreCase(outcome));
        Page<AuditEntry> entries = trail.search(filter, page);
        // Every action that has records, by what it means: code → label, in the order the labels read best.
        Map<String, String> actions = new LinkedHashMap<>();
        trail.actions().stream()
                .sorted((a, b) -> AuditActionLabels.label(a).compareToIgnoreCase(AuditActionLabels.label(b)))
                .forEach(code -> actions.put(code, AuditActionLabels.label(code)));
        model.addAttribute("entries", entries);
        model.addAttribute("filter", filter);
        model.addAttribute("outcome", filter.failedOnly() ? FAILED : null);
        model.addAttribute("actions", actions);
        model.addAttribute("usernames", trail.usernames());
        model.addAttribute("retention", describe(retention));
        return "admin/audit/list";
    }

    /** P30D → "30 days", PT12H → "12 hours". */
    static String describe(Duration duration) {
        long days = duration.toDays();
        if (days >= 1) {
            return days + (days == 1 ? " day" : " days");
        }
        long hours = Math.max(1, duration.toHours());
        return hours + (hours == 1 ? " hour" : " hours");
    }
}
