package ukma.jpay.scheduling;

import net.javacrumbs.shedlock.core.ClockProvider;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import net.javacrumbs.shedlock.support.Utils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import ukma.jpay.support.IntegrationTest;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Logic of the ShedLock jobs and the lock itself. The cron triggers are switched off ({@code -}) so the real
 * scheduler cannot take a lock or add rows while a test runs.
 */
@IntegrationTest
@TestPropertySource(properties = {
        "jpay.scheduling.daily-summary.cron=-",
        "jpay.scheduling.retry-sweep.cron=-",
        "jpay.scheduling.provider-health.cron=-"
})
class ShedLockJobsIT {

    @Autowired
    private DailyPaymentSummaryJob dailyPaymentSummaryJob;
    @Autowired
    private FailedPaymentRetrySweepJob failedPaymentRetrySweepJob;
    @Autowired
    private ProviderHealthSnapshotJob providerHealthSnapshotJob;
    @Autowired
    private LockProvider lockProvider;
    @Autowired
    private JdbcClient jdbc;

    /**
     * Expires every lock left by a previous test (lockAtLeastFor keeps it for 30 s). The rows are kept, not
     * deleted: the provider remembers which lock rows it has created and only updates them afterwards.
     */
    @BeforeEach
    void expireAllLocks() {
        jdbc.sql("UPDATE shedlock SET lock_until = locked_at").update();
    }

    @Test
    void dailySummaryCountsOnlyThatDaysPaymentsByOutcome() {
        LocalDate day = LocalDate.of(2025, 3, 15);
        OffsetDateTime noon = day.atTime(12, 0).atOffset(ZoneOffset.UTC);
        insertPayment("SUCCEEDED", noon);
        insertPayment("FAILED", noon.plusHours(1));
        insertPayment("PROCESSING", noon.plusHours(2));
        insertPayment("SUCCEEDED", noon.minusDays(1));   // previous day, not counted

        DailyPaymentSummaryJob.Summary summary = dailyPaymentSummaryJob.recordSummary(day);

        assertThat(summary).isEqualTo(new DailyPaymentSummaryJob.Summary(day, 3, 1, 1));
        Map<String, Object> row = jdbc.sql("""
                        SELECT payment_count, succeeded_count, failed_count, computed_by
                        FROM payment_daily_summary WHERE summary_date = ?
                        """)
                .param(day)
                .query().singleRow();
        assertThat(row).containsEntry("payment_count", 3L)
                .containsEntry("succeeded_count", 1L)
                .containsEntry("failed_count", 1L)
                .containsEntry("computed_by", Utils.getHostname());
    }

    @Test
    void dailySummaryIsSkippedWhileAnotherInstanceHoldsTheLock() {
        long before = summaryRows();

        SimpleLock foreignLock = holdLock("dailyPaymentSummary");
        dailyPaymentSummaryJob.run();
        assertThat(summaryRows()).isEqualTo(before);

        release(foreignLock);
        dailyPaymentSummaryJob.run();
        assertThat(summaryRows()).isEqualTo(before + 1);
    }

    @Test
    void lockAtLeastForBlocksAnImmediateSecondRun() {
        long before = summaryRows();

        dailyPaymentSummaryJob.run();
        dailyPaymentSummaryJob.run();   // within lockAtLeastFor = 30 s, as a second instance would be

        assertThat(summaryRows()).isEqualTo(before + 1);
        Map<String, Object> lock = jdbc.sql("""
                        SELECT locked_by, EXTRACT(EPOCH FROM lock_until - locked_at) AS held_seconds
                        FROM shedlock WHERE name = 'dailyPaymentSummary'
                        """)
                .query().singleRow();
        assertThat(lock.get("locked_by")).isEqualTo(Utils.getHostname());
        assertThat(((Number) lock.get("held_seconds")).doubleValue()).isEqualTo(30.0);
    }

    @Test
    void retrySweepQueuesEachFailedPaymentOnce() {
        UUID failed = insertPayment("FAILED", OffsetDateTime.now(ZoneOffset.UTC));
        UUID processing = insertPayment("PROCESSING", OffsetDateTime.now(ZoneOffset.UTC));

        assertThat(failedPaymentRetrySweepJob.queueFailedPayments()).isPositive();
        assertThat(failedPaymentRetrySweepJob.queueFailedPayments()).isZero();

        assertThat(queuedTimes(failed)).isEqualTo(1);
        assertThat(queuedTimes(processing)).isZero();
    }

    @Test
    void retrySweepIsSkippedWhileAnotherInstanceHoldsTheLock() {
        UUID failed = insertPayment("FAILED", OffsetDateTime.now(ZoneOffset.UTC));

        SimpleLock foreignLock = holdLock("failedPaymentRetrySweep");
        failedPaymentRetrySweepJob.run();
        assertThat(queuedTimes(failed)).isZero();

        release(foreignLock);
        failedPaymentRetrySweepJob.run();
        assertThat(queuedTimes(failed)).isEqualTo(1);
    }

    @Test
    void providerHealthSnapshotCountsAttemptsWithinWindow() {
        String providerId = insertProvider();
        UUID payment = insertPayment("PROCESSING", OffsetDateTime.now(ZoneOffset.UTC), providerId);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        insertAttempt(payment, providerId, 1, "FAILED", now.minusMinutes(10));
        insertAttempt(payment, providerId, 2, "SUCCEEDED", now.minusMinutes(5));
        insertAttempt(payment, providerId, 3, "FAILED", now.minusHours(3));   // outside the 1 h window

        int providers = providerHealthSnapshotJob.recordSnapshot(now);

        Long providerCount = jdbc.sql("SELECT count(*) FROM payment_providers").query(Long.class).single();
        assertThat(providers).isEqualTo(providerCount.intValue());
        Map<String, Object> row = jdbc.sql("""
                        SELECT attempt_count, failed_count, computed_by
                        FROM provider_health_snapshot WHERE provider_id = ?
                        """)
                .param(providerId)
                .query().singleRow();
        assertThat(row).containsEntry("attempt_count", 2L)
                .containsEntry("failed_count", 1L)
                .containsEntry("computed_by", Utils.getHostname());
    }

    @Test
    void providerHealthSnapshotIsSkippedWhileAnotherInstanceHoldsTheLock() {
        long before = snapshotRows();

        SimpleLock foreignLock = holdLock("providerHealthSnapshot");
        providerHealthSnapshotJob.run();
        assertThat(snapshotRows()).isEqualTo(before);

        release(foreignLock);
        providerHealthSnapshotJob.run();
        assertThat(snapshotRows()).isGreaterThan(before);
    }

    /** Takes the job's lock directly through the provider, as another instance would. */
    private SimpleLock holdLock(String name) {
        LockConfiguration config = new LockConfiguration(ClockProvider.now(), name, Duration.ofMinutes(1), Duration.ZERO);
        return lockProvider.lock(config).orElseThrow(() -> new AssertionError("lock " + name + " is not free"));
    }

    /**
     * Unlocking sets {@code lock_until} to the current DB time, rounded to TIMESTAMP(3); wait past that
     * millisecond so the next attempt cannot still see the lock as held.
     */
    private static void release(SimpleLock lock) {
        lock.unlock();
        try {
            Thread.sleep(5);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private long summaryRows() {
        return jdbc.sql("SELECT count(*) FROM payment_daily_summary").query(Long.class).single();
    }

    private long snapshotRows() {
        return jdbc.sql("SELECT count(*) FROM provider_health_snapshot").query(Long.class).single();
    }

    private long queuedTimes(UUID paymentId) {
        return jdbc.sql("SELECT count(*) FROM payment_retry_queue WHERE payment_id = ?")
                .param(paymentId)
                .query(Long.class).single();
    }

    private UUID insertPayment(String status, OffsetDateTime createdAt) {
        return insertPayment(status, createdAt, "stripe");
    }

    private UUID insertPayment(String status, OffsetDateTime createdAt, String providerId) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO payments (id, version, status, amount, currency, merchant_reference, provider_id, created_at)
                VALUES (?, 0, ?, ?, 'USD', ?, ?, ?)
                """)
                .param(id)
                .param(status)
                .param(new BigDecimal("10.00"))
                .param("shedlock-" + id)
                .param(providerId)
                .param(createdAt)
                .update();
        return id;
    }

    private String insertProvider() {
        String id = "health-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.sql("INSERT INTO payment_providers (id, name, priority) VALUES (?, ?, 99)")
                .param(id)
                .param("Health " + id)
                .update();
        return id;
    }

    private void insertAttempt(UUID paymentId, String providerId, int number, String result, OffsetDateTime createdAt) {
        jdbc.sql("""
                INSERT INTO payment_attempts (id, payment_id, provider_id, attempt_number, result, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """)
                .param(UUID.randomUUID())
                .param(paymentId)
                .param(providerId)
                .param(number)
                .param(result)
                .param(createdAt)
                .update();
    }
}
