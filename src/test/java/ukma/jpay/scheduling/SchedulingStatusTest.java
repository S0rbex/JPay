package ukma.jpay.scheduling;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class SchedulingStatusTest {

    private static final ZoneId KYIV = ZoneId.of("Europe/Kyiv");

    @Test
    void nextRunFollowsTheCronInTheServersZone() {
        Instant now = Instant.parse("2026-12-10T12:16:00Z"); // 14:16 in Kyiv

        assertThat(SchedulingStatus.nextRun("0 */15 * * * *", now, KYIV))
                .isEqualTo(Instant.parse("2026-12-10T12:30:00Z"));
        // Every day at 03:00 Kyiv time: tomorrow, 01:00 UTC in winter.
        assertThat(SchedulingStatus.nextRun("0 0 3 * * *", now, KYIV))
                .isEqualTo(Instant.parse("2026-12-11T01:00:00Z"));
    }

    @Test
    void aJobTurnedOffWithADashHasNoNextRun() {
        // "-" is Spring's documented way to switch a @Scheduled cron off (Scheduled.CRON_DISABLED).
        assertThat(SchedulingStatus.nextRun("-", Instant.parse("2026-12-10T12:16:00Z"), KYIV)).isNull();
    }

    @Test
    void aRunExactlyNowIsAlreadyHappeningSoTheNextOneIsLater() {
        Instant now = Instant.parse("2026-12-10T12:30:00Z");

        assertThat(SchedulingStatus.nextRun("0 */15 * * * *", now, KYIV))
                .isEqualTo(Instant.parse("2026-12-10T12:45:00Z"));
    }
}
