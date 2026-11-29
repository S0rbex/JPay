package ukma.jpay.scheduling;

import net.javacrumbs.shedlock.core.LockAssert;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import net.javacrumbs.shedlock.support.Utils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * Records a snapshot of today's payments (total, succeeded, failed) as one row in {@code payment_daily_summary}.
 * Every run adds a row, so a run on two instances at once would leave a duplicate.
 */
@Component
class DailyPaymentSummaryJob {

    private static final Logger log = LoggerFactory.getLogger(DailyPaymentSummaryJob.class);

    private final JdbcClient jdbc;

    DailyPaymentSummaryJob(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(cron = "${jpay.scheduling.daily-summary.cron:0 0 * * * *}")
    @SchedulerLock(name = "dailyPaymentSummary", lockAtLeastFor = "PT30S", lockAtMostFor = "PT4M")
    public void run() {
        LockAssert.assertLocked();
        Summary summary = recordSummary(LocalDate.now(ZoneOffset.UTC));
        log.info("Daily payment summary for {}: {} payment(s), {} succeeded, {} failed",
                summary.date(), summary.payments(), summary.succeeded(), summary.failed());
    }

    Summary recordSummary(LocalDate date) {
        OffsetDateTime from = date.atStartOfDay().atOffset(ZoneOffset.UTC);
        Summary summary = jdbc.sql("""
                        SELECT count(*) AS payments,
                               count(CASE WHEN status = 'SUCCEEDED' THEN 1 END) AS succeeded,
                               count(CASE WHEN status = 'FAILED' THEN 1 END) AS failed
                        FROM payments
                        WHERE created_at >= :from AND created_at < :to
                        """)
                .param("from", from)
                .param("to", from.plusDays(1))
                .query((rs, row) -> new Summary(date, rs.getLong("payments"), rs.getLong("succeeded"),
                        rs.getLong("failed")))
                .single();
        jdbc.sql("""
                        INSERT INTO payment_daily_summary
                            (summary_date, payment_count, succeeded_count, failed_count, computed_at, computed_by)
                        VALUES (:date, :payments, :succeeded, :failed, :computedAt, :computedBy)
                        """)
                .param("date", date)
                .param("payments", summary.payments())
                .param("succeeded", summary.succeeded())
                .param("failed", summary.failed())
                .param("computedAt", OffsetDateTime.now(ZoneOffset.UTC))
                .param("computedBy", Utils.getHostname())
                .update();
        return summary;
    }

    record Summary(LocalDate date, long payments, long succeeded, long failed) {
    }
}
