package ukma.jpay.payments.web.page;

import org.junit.jupiter.api.Test;
import ukma.jpay.payments.domain.TransactionStatus;
import ukma.jpay.payments.web.page.PaymentLog.TrackStep;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentPageHelpersTest {

    private final PageUi ui = new PageUi();

    @Test
    void amountUsesSpaceForThousandsAndTwoDecimals() {
        assertThat(ui.amount(new BigDecimal("1250"))).isEqualTo("1 250.00");
        assertThat(ui.amount(new BigDecimal("19.9"))).isEqualTo("19.90");
        assertThat(ui.amount(new BigDecimal("1234567.005"))).isEqualTo("1 234 567.01");
    }

    @Test
    void durationIsRoundedToWhatAPersonWouldSay() {
        assertThat(ui.duration(Duration.ofSeconds(59))).isEqualTo("0 min");
        assertThat(ui.duration(Duration.ofMinutes(30))).isEqualTo("30 min");
        assertThat(ui.duration(Duration.ofMinutes(60))).isEqualTo("1 h");
        assertThat(ui.duration(Duration.ofMinutes(134))).isEqualTo("2 h 14 min");
        assertThat(ui.duration(Duration.ofHours(48))).isEqualTo("2 d");
        assertThat(ui.duration(Duration.ofHours(76).plusMinutes(5))).isEqualTo("3 d 4 h");
        assertThat(ui.duration(Duration.ofMinutes(-5))).isEqualTo("0 min");
    }

    @Test
    void ordinalSaysFirstSecondThird() {
        assertThat(ui.ordinal(1)).isEqualTo("1st");
        assertThat(ui.ordinal(2)).isEqualTo("2nd");
        assertThat(ui.ordinal(3)).isEqualTo("3rd");
        assertThat(ui.ordinal(4)).isEqualTo("4th");
        assertThat(ui.ordinal(11)).isEqualTo("11th");
        assertThat(ui.ordinal(12)).isEqualTo("12th");
        assertThat(ui.ordinal(22)).isEqualTo("22nd");
        assertThat(ui.ordinal(113)).isEqualTo("113th");
    }

    @Test
    void shortIdIsFirstEightCharacters() {
        assertThat(ui.shortId(UUID.fromString("3f2a9c1e-0000-0000-0000-000000000000"))).isEqualTo("3f2a9c1e");
    }

    @Test
    void processingTrackShowsWhatComesNext() {
        assertThat(PaymentLog.track(TransactionStatus.PROCESSING))
                .extracting(TrackStep::label, TrackStep::state)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Initiated", "done"),
                        org.assertj.core.groups.Tuple.tuple("Processing", "current"),
                        org.assertj.core.groups.Tuple.tuple("Succeeded or failed", "next"));
    }

    @Test
    void failedTrackEndsAtFailed() {
        assertThat(PaymentLog.track(TransactionStatus.FAILED))
                .last()
                .isEqualTo(new TrackStep("Failed", "current"));
    }

    @Test
    void cardNumberIsShownInGroupsOfFour() {
        assertThat(ui.cardGroups("4242424242424242")).isEqualTo("4242 4242 4242 4242");
        assertThat(ui.cardGroups("378282246310005")).isEqualTo("3782 8224 6310 005");
    }
}
