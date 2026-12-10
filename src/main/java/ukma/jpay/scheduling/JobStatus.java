package ukma.jpay.scheduling;

import java.time.Duration;
import java.time.Instant;

/**
 * One background job as the admin overview shows it.
 *
 * @param key         stable id: {@code providerHealth}, {@code retrySweep}, {@code dailySummary},
 *                    {@code staleMonitor}, {@code auditRetention} or {@code paymentReport}
 * @param recorded    whether JPay keeps a record of its runs: jobs under a ShedLock lock do (in {@code shedlock}),
 *                    jobs that run on every instance don't
 * @param lastRun     when it last started, or null when not recorded or not run yet
 * @param lastRunOn   the instance (host name) it last ran on, or null
 * @param nextRun     when it runs next, for jobs on a cron schedule; null for {@code paymentReport}
 * @param every       for jobs at a fixed rate ({@code paymentReport}): how often; otherwise null
 */
public record JobStatus(String key, String name, String description, boolean recorded,
                        Instant lastRun, String lastRunOn, Instant nextRun, Duration every) {
}
