package ukma.jpay.scheduling;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What the background jobs have been doing, for the admin overview: when each last ran and runs next, and what the
 * jobs that record results recorded most recently. The schedules come from the same properties, with the same
 * defaults, as the jobs' own {@code @Scheduled} annotations.
 */
@Component
public class SchedulingStatus {

    private final JdbcClient jdbc;
    private final ZoneId zone = ZoneId.systemDefault();
    private final List<Definition> definitions;
    /** How far back a health snapshot counts attempts; an older snapshot no longer describes "now". */
    private final Duration healthWindow;

    public SchedulingStatus(
            JdbcClient jdbc,
            @Value("${jpay.scheduling.provider-health.cron:0 */15 * * * *}") String providerHealthCron,
            @Value("${jpay.scheduling.retry-sweep.cron:0 */10 * * * *}") String retrySweepCron,
            @Value("${jpay.scheduling.daily-summary.cron:0 0 * * * *}") String dailySummaryCron,
            @Value("${jpay.scheduling.stale-monitor.cron:0 */5 * * * *}") String staleMonitorCron,
            @Value("${jpay.scheduling.audit-retention.cron:0 0 3 * * *}") String auditRetentionCron,
            @Value("${jpay.scheduling.payment-report.rate:PT30S}") Duration paymentReportRate,
            @Value("${jpay.scheduling.provider-health.window:PT1H}") Duration healthWindow) {
        this.jdbc = jdbc;
        this.healthWindow = healthWindow;
        this.definitions = List.of(
                new Definition("providerHealth", "Provider health",
                        "Counts each provider's attempts and failures in the last hour",
                        "providerHealthSnapshot", providerHealthCron, null),
                new Definition("retrySweep", "Retry sweep",
                        "Queues failed payments to try again",
                        "failedPaymentRetrySweep", retrySweepCron, null),
                new Definition("dailySummary", "Daily summary",
                        "Counts today's payments by result",
                        "dailyPaymentSummary", dailySummaryCron, null),
                new Definition("staleMonitor", "Stale payment check",
                        "Warns in the log about payments waiting on a provider too long",
                        null, staleMonitorCron, null),
                new Definition("auditRetention", "Audit cleanup",
                        "Deletes audit records older than the retention period",
                        null, auditRetentionCron, null),
                new Definition("paymentReport", "Payment report",
                        "Logs how many payments are in each status",
                        null, null, paymentReportRate));
    }

    /** Every background job, in a fixed order, with its last and next run as of {@code now}. */
    public List<JobStatus> jobs(Instant now) {
        Map<String, LockRow> locks = jdbc.sql("SELECT name, locked_at, locked_by FROM shedlock")
                .query((rs, rowNum) -> new LockRow(rs.getString("name"),
                        utc(rs.getTimestamp("locked_at")), rs.getString("locked_by")))
                .list().stream()
                .collect(Collectors.toMap(LockRow::name, Function.identity()));
        return definitions.stream().map(definition -> {
            LockRow lock = definition.lockName() == null ? null : locks.get(definition.lockName());
            return new JobStatus(definition.key(), definition.name(), definition.description(),
                    definition.lockName() != null,
                    lock == null ? null : lock.lockedAt(),
                    lock == null ? null : lock.lockedBy(),
                    definition.cron() == null ? null : nextRun(definition.cron(), now, zone),
                    definition.every());
        }).toList();
    }

    /**
     * The newest snapshot of each provider, in provider id order, if it was taken within the last window
     * ({@code jpay.scheduling.provider-health.window}) before {@code now}. An older one (the job stopped, or the
     * server was down) would pass yesterday's numbers off as the last hour's, so it is left out.
     */
    public List<ProviderHealth> latestHealth(Instant now) {
        return jdbc.sql("""
                        SELECT DISTINCT ON (provider_id)
                               provider_id, attempt_count, failed_count, window_start, computed_at
                        FROM provider_health_snapshot
                        WHERE computed_at > :since
                        ORDER BY provider_id, computed_at DESC, id DESC""")
                .param("since", OffsetDateTime.ofInstant(now.minus(healthWindow), ZoneOffset.UTC))
                .query((rs, rowNum) -> new ProviderHealth(rs.getString("provider_id"),
                        rs.getLong("attempt_count"), rs.getLong("failed_count"),
                        rs.getTimestamp("window_start").toInstant(), rs.getTimestamp("computed_at").toInstant()))
                .list();
    }

    /** The daily summary job's most recent row, if it has run at all. */
    public Optional<DailySummary> latestDailySummary() {
        return jdbc.sql("""
                        SELECT summary_date, payment_count, succeeded_count, failed_count, computed_at
                        FROM payment_daily_summary ORDER BY computed_at DESC, id DESC LIMIT 1""")
                .query((rs, rowNum) -> new DailySummary(rs.getDate("summary_date").toLocalDate(),
                        rs.getLong("payment_count"), rs.getLong("succeeded_count"), rs.getLong("failed_count"),
                        rs.getTimestamp("computed_at").toInstant()))
                .optional();
    }

    /** Failed payments the retry sweep has queued to try again. */
    public long retryQueueSize() {
        return jdbc.sql("SELECT count(*) FROM payment_retry_queue").query(Long.class).single();
    }

    /**
     * The first time after {@code now} that {@code cron} fires, in the server's time zone (as Spring runs it);
     * null when the job is turned off with {@code "-"} ({@link Scheduled#CRON_DISABLED}).
     */
    static Instant nextRun(String cron, Instant now, ZoneId zone) {
        if (Scheduled.CRON_DISABLED.equals(cron)) {
            return null;
        }
        var next = CronExpression.parse(cron).next(now.atZone(zone));
        return next == null ? null : next.toInstant();
    }

    /** ShedLock keeps lock times as UTC wall-clock time in a column without a zone ({@code usingDbTime()}). */
    private static Instant utc(Timestamp timestamp) {
        if (timestamp == null) {
            return null;
        }
        LocalDateTime wallClock = timestamp.toLocalDateTime();
        return wallClock.toInstant(ZoneOffset.UTC);
    }

    private record Definition(String key, String name, String description, String lockName, String cron,
                              Duration every) {
    }

    private record LockRow(String name, Instant lockedAt, String lockedBy) {
    }
}
