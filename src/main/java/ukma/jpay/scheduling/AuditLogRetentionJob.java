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
 * Deletes audit records older than the configured retention period.
 */
@Component
class AuditLogRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(AuditLogRetentionJob.class);

    private final JdbcClient jdbc;
    private final Duration retention;

    AuditLogRetentionJob(JdbcClient jdbc,
                         @Value("${jpay.scheduling.audit-retention.max-age:P30D}") Duration retention) {
        this.jdbc = jdbc;
        this.retention = retention;
    }

    @Scheduled(cron = "${jpay.scheduling.audit-retention.cron:0 0 3 * * *}")
    public void purge() {
        int removed = purgeOlderThanRetention();
        log.info("Audit retention: removed {} record(s) older than {}", removed, retention);
    }

    int purgeOlderThanRetention() {
        OffsetDateTime cutoff = OffsetDateTime.now(ZoneOffset.UTC).minus(retention);
        return jdbc.sql("DELETE FROM audit_log WHERE occurred_at < ?")
                .param(cutoff)
                .update();
    }
}
