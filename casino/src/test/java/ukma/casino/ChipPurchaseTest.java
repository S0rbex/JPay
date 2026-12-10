package ukma.casino;

import org.junit.jupiter.api.Test;
import ukma.casino.ChipPurchase.Outcome;
import ukma.casino.ChipPurchase.Settlement;
import ukma.casino.ChipPurchase.State;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ChipPurchaseTest {

    private final Player player = new Player(UUID.randomUUID());
    private final ChipPurchase purchase = new ChipPurchase(UUID.randomUUID(), 500);

    @Test
    void aNewPlayerStartsWith500ChipsOnTheHouse() {
        assertThat(player.getBalance()).isEqualTo(Player.STARTING_CHIPS).isEqualTo(500);
    }

    @Test
    void creditsAPaidPackOnlyOnce() {
        assertThat(purchase.settle(player, "INITIATED", false)).isEmpty();
        assertThat(purchase.settle(player, "SUCCEEDED", false)).contains(new Settlement(Outcome.CREDITED, 500, 0));
        assertThat(purchase.settle(player, "SUCCEEDED", false)).isEmpty();

        assertThat(player.getBalance()).isEqualTo(1000);
    }

    @Test
    void takesARefundedPackBackOnlyOnce() {
        purchase.settle(player, "SUCCEEDED", false);

        assertThat(purchase.settle(player, "REFUNDED", false)).contains(new Settlement(Outcome.TAKEN_BACK, 500, 500));
        assertThat(purchase.settle(player, "REFUNDED", false)).isEmpty();

        assertThat(player.getBalance()).isEqualTo(500);
    }

    @Test
    void aRefundNeverTakesTheBalanceBelowZero() {
        purchase.settle(player, "SUCCEEDED", false);
        player.play(880, 0, 0);

        Settlement settlement = purchase.settle(player, "REFUNDED", false).orElseThrow();

        assertThat(settlement).isEqualTo(new Settlement(Outcome.TAKEN_BACK, 500, 120));
        assertThat(player.getBalance()).isZero();
        assertThat(Cashier.notice(settlement, null)).isEqualTo(new Cashier.Notice(false, "−120 chips.",
                "Your payment for 500 chips was refunded. You'd already played the rest."));
    }

    @Test
    void aPackRefundedBeforeItWasCreditedChangesNothing() {
        assertThat(purchase.settle(player, "REFUNDED", false))
                .contains(new Settlement(Outcome.REFUNDED_BEFORE_CREDIT, 500, 0));
        assertThat(purchase.settle(player, "REFUNDED", false)).isEmpty();

        assertThat(player.getBalance()).isEqualTo(500);
    }

    @Test
    void anUnpaidPackIsClosedWhenItFailsOrExpires() {
        purchase.settle(player, "PROCESSING", false);
        assertThat(purchase.getState()).isEqualTo(State.WAITING);

        purchase.settle(player, "INITIATED", true);
        assertThat(purchase.getState()).isEqualTo(State.CLOSED);

        var failed = new ChipPurchase(UUID.randomUUID(), 100);
        failed.settle(player, "FAILED", false);
        assertThat(failed.getState()).isEqualTo(State.CLOSED);
        assertThat(player.getBalance()).isEqualTo(500);
    }

    @Test
    void aSpinNeedsEnoughChips() {
        assertThat(player.play(495, 0, 0)).isTrue();
        assertThat(player.play(10, 500, 0)).isFalse();

        assertThat(player.getBalance()).isEqualTo(5);
    }
}
