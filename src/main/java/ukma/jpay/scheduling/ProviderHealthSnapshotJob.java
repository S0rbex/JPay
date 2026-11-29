package ukma.jpay.scheduling;

import net.javacrumbs.shedlock.core.LockAssert;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import net.javacrumbs.shedlock.support.Utils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * For every provider, records how many payment attempts it got within the window and how many of them failed,
 * one row per provider in {@code provider_health_snapshot}. A run on two instances would double the rows.
 */
@Component
class ProviderHealthSnapshotJob {

    private static final Logger log = LoggerFactory.getLogger(ProviderHealthSnapshotJob.class);

    private final JdbcClient jdbc;
    private final Duration window;

    ProviderHealthSnapshotJob(JdbcClient jdbc,
                              @Value("${jpay.scheduling.provider-health.window:PT1H}") Duration window) {
        this.jdbc = jdbc;
        this.window = window;
    }

    @Scheduled(cron = "${jpay.scheduling.provider-health.cron:0 */15 * * * *}")
    @SchedulerLock(name = "providerHealthSnapshot", lockAtLeastFor = "PT30S", lockAtMostFor = "PT5M")
    public void run() {
        LockAssert.assertLocked();
        int providers = recordSnapshot(OffsetDateTime.now(ZoneOffset.UTC));
        log.info("Provider health snapshot: recorded {} provider(s) for the last {}", providers, window);
    }

    int recordSnapshot(OffsetDateTime now) {
        return jdbc.sql("""
                        INSERT INTO provider_health_snapshot
                            (provider_id, attempt_count, failed_count, window_start, computed_at, computed_by)
                        SELECT pp.id, count(a.id), count(CASE WHEN a.result = 'FAILED' THEN 1 END),
                               :windowStart, :computedAt, :computedBy
                        FROM payment_providers pp
                        LEFT JOIN payment_attempts a ON a.provider_id = pp.id AND a.created_at >= :windowStart
                        GROUP BY pp.id
                        """)
                .param("windowStart", now.minus(window))
                .param("computedAt", now)
                .param("computedBy", Utils.getHostname())
                .update();
    }
}
