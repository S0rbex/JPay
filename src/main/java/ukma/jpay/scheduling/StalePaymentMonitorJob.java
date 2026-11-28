package ukma.jpay.scheduling;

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
 * Warns about payments left in {@code PROCESSING} longer than the configured threshold.
 */
@Component
class StalePaymentMonitorJob {

    private static final Logger log = LoggerFactory.getLogger(StalePaymentMonitorJob.class);

    private final JdbcClient jdbc;
    private final Duration threshold;

    StalePaymentMonitorJob(JdbcClient jdbc,
                           @Value("${jpay.scheduling.stale-monitor.threshold:PT30M}") Duration threshold) {
        this.jdbc = jdbc;
        this.threshold = threshold;
    }

    @Scheduled(cron = "${jpay.scheduling.stale-monitor.cron:0 */5 * * * *}")
    public void monitor() {
        long stale = countStale();
        if (stale > 0) {
            log.warn("{} payment(s) stuck in PROCESSING longer than {}", stale, threshold);
        } else {
            log.info("No payments stuck in PROCESSING longer than {}", threshold);
        }
    }

    long countStale() {
        OffsetDateTime cutoff = OffsetDateTime.now(ZoneOffset.UTC).minus(threshold);
        return jdbc.sql("SELECT count(*) FROM payments WHERE status = 'PROCESSING' AND created_at < ?")
                .param(cutoff)
                .query(Long.class)
                .single();
    }
}
