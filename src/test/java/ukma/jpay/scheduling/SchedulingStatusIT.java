package ukma.jpay.scheduling;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import ukma.jpay.support.IntegrationTest;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** What the admin overview reads about the background jobs: their last runs, and what they recorded. */
@IntegrationTest
class SchedulingStatusIT {

    @Autowired
    private SchedulingStatus status;
    @Autowired
    private JdbcClient jdbc;

    @Test
    void listsEveryJobWithItsLastAndNextRun() {
        Instant lockedAt = Instant.now().minus(7, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MILLIS);
        // ShedLock keeps lock times as UTC wall-clock time, without a zone.
        jdbc.sql("""
                        INSERT INTO shedlock (name, lock_until, locked_at, locked_by)
                        VALUES ('failedPaymentRetrySweep', ?, ?, 'jpay-test')
                        ON CONFLICT (name) DO UPDATE
                        SET lock_until = excluded.lock_until, locked_at = excluded.locked_at,
                            locked_by = excluded.locked_by""")
                .params(utc(lockedAt), utc(lockedAt))
                .update();

        Instant now = Instant.now();
        var jobs = status.jobs(now);

        assertThat(jobs).extracting(JobStatus::key).containsExactly(
                "providerHealth", "retrySweep", "dailySummary", "staleMonitor", "auditRetention", "paymentReport");
        JobStatus sweep = jobs.get(1);
        assertThat(sweep.name()).isEqualTo("Retry sweep");
        assertThat(sweep.recorded()).isTrue();
        assertThat(sweep.lastRun()).isEqualTo(lockedAt);
        assertThat(sweep.lastRunOn()).isEqualTo("jpay-test");
        assertThat(sweep.nextRun()).isAfter(now);

        JobStatus stale = jobs.get(3);
        assertThat(stale.recorded()).isFalse();
        assertThat(stale.lastRun()).isNull();
        assertThat(stale.nextRun()).isAfter(now);

        JobStatus report = jobs.get(5);
        assertThat(report.nextRun()).isNull();
        assertThat(report.every()).isNotNull();
    }

    @Test
    void latestHealthIsTheNewestSnapshotOfEachProvider() {
        String provider = "health-" + UUID.randomUUID().toString().substring(0, 8);
        // PostgreSQL keeps microseconds and rounds the rest; Linux clocks give nanoseconds, so start at whole micros.
        OffsetDateTime older = OffsetDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS).minusMinutes(30);
        OffsetDateTime newer = older.plusMinutes(15);
        insertSnapshot(provider, 10, 4, older);
        insertSnapshot(provider, 42, 2, newer);

        assertThat(status.latestHealth(Instant.now())).filteredOn(health -> health.providerId().equals(provider))
                .singleElement()
                .satisfies(health -> {
                    assertThat(health.attempts()).isEqualTo(42);
                    assertThat(health.failed()).isEqualTo(2);
                    assertThat(health.computedAt()).isEqualTo(newer.toInstant().truncatedTo(ChronoUnit.MICROS));
                });
    }

    @Test
    void aSnapshotOlderThanItsWindowIsNotCurrentHealth() {
        // The job stopped (or the server was down): yesterday's numbers are not "the last hour".
        String provider = "stale-" + UUID.randomUUID().toString().substring(0, 8);
        insertSnapshot(provider, 42, 2, OffsetDateTime.now(ZoneOffset.UTC).minusHours(2));

        assertThat(status.latestHealth(Instant.now()))
                .noneMatch(health -> health.providerId().equals(provider));
    }

    @Test
    void latestDailySummaryAndRetryQueue() {
        long queued = status.retryQueueSize();
        UUID paymentId = UUID.randomUUID();
        jdbc.sql("INSERT INTO payment_retry_queue (payment_id, queued_at, queued_by) VALUES (?, now(), 'test')")
                .param(paymentId).update();
        // Computed tomorrow, so it is the latest one whatever else the database holds.
        Long summaryId = jdbc.sql("""
                        INSERT INTO payment_daily_summary
                            (summary_date, payment_count, succeeded_count, failed_count, computed_at, computed_by)
                        VALUES (?, 14, 9, 2, now() + interval '1 day', 'test') RETURNING id""")
                .param(LocalDate.of(2099, 1, 1)).query(Long.class).single();
        try {
            assertThat(status.retryQueueSize()).isEqualTo(queued + 1);
            assertThat(status.latestDailySummary()).hasValueSatisfying(summary -> {
                assertThat(summary.date()).isEqualTo(LocalDate.of(2099, 1, 1));
                assertThat(summary.payments()).isEqualTo(14);
                assertThat(summary.succeeded()).isEqualTo(9);
                assertThat(summary.failed()).isEqualTo(2);
            });
        } finally {
            jdbc.sql("DELETE FROM payment_retry_queue WHERE payment_id = ?").param(paymentId).update();
            jdbc.sql("DELETE FROM payment_daily_summary WHERE id = ?").param(summaryId).update();
        }
    }

    private void insertSnapshot(String provider, long attempts, long failed, OffsetDateTime computedAt) {
        jdbc.sql("""
                        INSERT INTO provider_health_snapshot
                            (provider_id, attempt_count, failed_count, window_start, computed_at, computed_by)
                        VALUES (?, ?, ?, ?, ?, 'test')""")
                .params(provider, attempts, failed, computedAt.minusHours(1), computedAt)
                .update();
    }

    private static java.time.LocalDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC).toLocalDateTime();
    }
}
