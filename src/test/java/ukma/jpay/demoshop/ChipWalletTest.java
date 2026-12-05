package ukma.jpay.demoshop;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ChipWalletTest {

    private final ChipWallet wallet = new ChipWallet();

    @Test
    void aNewPlayerStartsWith500ChipsOnTheHouse() {
        assertThat(wallet.balance()).isEqualTo(ChipWallet.STARTING_CHIPS).isEqualTo(500);
    }

    @Test
    void creditsAPaidCheckoutOnlyOnce() {
        UUID paymentId = UUID.randomUUID();
        wallet.expect(paymentId, 500);

        assertThat(wallet.credit(paymentId)).isEqualTo(500);
        assertThat(wallet.credit(paymentId)).isZero();
        assertThat(wallet.balance()).isEqualTo(ChipWallet.STARTING_CHIPS + 500);
    }

    @Test
    void ignoresPaymentsItDidNotOpen() {
        assertThat(wallet.credit(UUID.randomUUID())).isZero();
        assertThat(wallet.balance()).isEqualTo(ChipWallet.STARTING_CHIPS);
    }

    @Test
    void takesABetOnlyWhenThereAreEnoughChips() {
        assertThat(wallet.take(ChipWallet.STARTING_CHIPS - 5)).isTrue();

        assertThat(wallet.take(10)).isFalse();
        assertThat(wallet.balance()).isEqualTo(5);
    }
}
