package ukma.jpay.payments.web.page;

import org.junit.jupiter.api.Test;
import ukma.jpay.payments.domain.TransactionStatus;
import ukma.jpay.payments.web.page.PaymentPageController.TrackStep;

import java.math.BigDecimal;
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
    void shortIdIsFirstEightCharacters() {
        assertThat(ui.shortId(UUID.fromString("3f2a9c1e-0000-0000-0000-000000000000"))).isEqualTo("3f2a9c1e");
    }

    @Test
    void processingTrackShowsWhatComesNext() {
        assertThat(PaymentPageController.track(TransactionStatus.PROCESSING))
                .extracting(TrackStep::label, TrackStep::state)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("Initiated", "done"),
                        org.assertj.core.groups.Tuple.tuple("Processing", "current"),
                        org.assertj.core.groups.Tuple.tuple("Succeeded or failed", "next"));
    }

    @Test
    void failedTrackEndsAtFailed() {
        assertThat(PaymentPageController.track(TransactionStatus.FAILED))
                .last()
                .isEqualTo(new TrackStep("Failed", "current"));
    }

    @Test
    void paymentFormAcceptsSpacesAndDecimalComma() {
        PaymentForm form = new PaymentForm();
        form.setAmount(" 1 250,5 ");
        assertThat(form.getAmount()).isEqualTo("1250.5");
        assertThat(form.amountValue()).isEqualByComparingTo("1250.50");
    }

    @Test
    void cardNumberIsShownInGroupsOfFour() {
        assertThat(ui.cardGroups("4242424242424242")).isEqualTo("4242 4242 4242 4242");
        assertThat(ui.cardGroups("378282246310005")).isEqualTo("3782 8224 6310 005");
    }
}
