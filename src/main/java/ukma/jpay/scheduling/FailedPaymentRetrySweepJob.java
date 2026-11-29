package ukma.jpay.scheduling;

import net.javacrumbs.shedlock.core.LockAssert;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import net.javacrumbs.shedlock.support.Utils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * Puts every {@code FAILED} payment that is not queued yet into {@code payment_retry_queue}. Two instances
 * sweeping at once would race to queue the same payments; the lock keeps it to one sweep at a time.
 */
@Component
class FailedPaymentRetrySweepJob {

    private static final Logger log = LoggerFactory.getLogger(FailedPaymentRetrySweepJob.class);

    private final JdbcClient jdbc;

    FailedPaymentRetrySweepJob(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(cron = "${jpay.scheduling.retry-sweep.cron:0 */10 * * * *}")
    @SchedulerLock(name = "failedPaymentRetrySweep", lockAtLeastFor = "PT30S", lockAtMostFor = "PT5M")
    public void run() {
        LockAssert.assertLocked();
        int queued = queueFailedPayments();
        log.info("Failed payment retry sweep: queued {} payment(s) for retry", queued);
    }

    int queueFailedPayments() {
        return jdbc.sql("""
                        INSERT INTO payment_retry_queue (payment_id, queued_at, queued_by)
                        SELECT p.id, :queuedAt, :queuedBy
                        FROM payments p
                        WHERE p.status = 'FAILED'
                          AND NOT EXISTS (SELECT 1 FROM payment_retry_queue q WHERE q.payment_id = p.id)
                        """)
                .param("queuedAt", OffsetDateTime.now(ZoneOffset.UTC))
                .param("queuedBy", Utils.getHostname())
                .update();
    }
}
