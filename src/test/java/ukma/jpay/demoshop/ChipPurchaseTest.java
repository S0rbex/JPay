package ukma.jpay.demoshop;

import org.junit.jupiter.api.Test;
import ukma.jpay.demoshop.ChipPurchaseEntity.Outcome;
import ukma.jpay.demoshop.ChipPurchaseEntity.Settlement;
import ukma.jpay.demoshop.ChipPurchaseEntity.State;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ChipPurchaseTest {

    private final PlayerEntity player = new PlayerEntity(UUID.randomUUID(), Instant.now());
    private final ChipPurchaseEntity purchase =
            new ChipPurchaseEntity(UUID.randomUUID(), player.getId(), 500, Instant.now());

    @Test
    void aNewPlayerStartsWith500ChipsOnTheHouse() {
        assertThat(player.getBalance()).isEqualTo(PlayerEntity.STARTING_CHIPS).isEqualTo(500);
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
        player.play(880, 0);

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

        var failed = new ChipPurchaseEntity(UUID.randomUUID(), player.getId(), 100, Instant.now());
        failed.settle(player, "FAILED", false);
        assertThat(failed.getState()).isEqualTo(State.CLOSED);
        assertThat(player.getBalance()).isEqualTo(500);
    }

    @Test
    void aSpinNeedsEnoughChips() {
        assertThat(player.play(495, 0)).isTrue();
        assertThat(player.play(10, 500)).isFalse();

        assertThat(player.getBalance()).isEqualTo(5);
    }
}
