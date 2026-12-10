package ukma.casino;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class SlotMachineTest {

    @Test
    void threeGpusPayTheJackpotAndThreeAwsClouds500() {
        assertThat(SlotMachine.payout(List.of("gpu", "gpu", "gpu"))).isEqualTo(1000);
        assertThat(SlotMachine.payout(List.of("aws", "aws", "aws"))).isEqualTo(500);
    }

    @Test
    void threeOfAMascotPay150() {
        assertThat(SlotMachine.payout(List.of("go", "go", "go"))).isEqualTo(150);
        assertThat(SlotMachine.payout(List.of("linux", "linux", "linux"))).isEqualTo(150);
    }

    @Test
    void threeDeploysStartFreeSpinsInsteadOfPayingChips() {
        List<String> deploys = List.of("deploy", "deploy", "deploy");
        assertThat(SlotMachine.payout(deploys)).isZero();
        assertThat(SlotMachine.freeSpins(deploys)).isEqualTo(SlotMachine.FREE_SPINS);
        assertThat(SlotMachine.freeSpins(List.of("deploy", "deploy", "go"))).isZero();
    }

    @Test
    void anyTwoPay20() {
        assertThat(SlotMachine.payout(List.of("rust", "rust", "java"))).isEqualTo(SlotMachine.PAIR);
        assertThat(SlotMachine.payout(List.of("java", "rust", "rust"))).isEqualTo(SlotMachine.PAIR);
        assertThat(SlotMachine.payout(List.of("deploy", "java", "deploy"))).isEqualTo(SlotMachine.PAIR);
    }

    @Test
    void threeDifferentPayNothing() {
        assertThat(SlotMachine.payout(List.of("gpu", "aws", "deploy"))).isZero();
    }

    @Test
    void aSpinShowsThreeKnownSymbolsAndMatchesItsPayout() {
        var random = new SplittableRandom(42);
        for (int i = 0; i < 1_000; i++) {
            var spin = SlotMachine.spin(random);
            assertThat(spin.reels()).hasSize(3).allMatch(SlotMachine.SYMBOLS::contains);
            assertThat(spin.win()).isEqualTo(SlotMachine.payout(spin.reels()));
            assertThat(spin.freeSpins()).isEqualTo(SlotMachine.freeSpins(spin.reels()));
            assertThat(spin.message()).isNotBlank();
        }
    }

    /**
     * Over all 729 pulls the machine pays 6 720 chips for 7 290 bet, and one pull starts 5 free spins. A free
     * spin is worth an average pull, so a pull is worth (6 720 / 729) / (1 - 5 / 729) chips: about 93 % of the bet.
     */
    @Test
    void paysBackAboutNinetyThreePercent() {
        int paid = 0;
        int freeSpins = 0;
        int pulls = 0;
        for (String a : SlotMachine.SYMBOLS) {
            for (String b : SlotMachine.SYMBOLS) {
                for (String c : SlotMachine.SYMBOLS) {
                    paid += SlotMachine.payout(List.of(a, b, c));
                    freeSpins += SlotMachine.freeSpins(List.of(a, b, c));
                    pulls++;
                }
            }
        }
        assertThat(paid).isEqualTo(6720);
        assertThat(freeSpins).isEqualTo(5);
        double perPull = ((double) paid / pulls) / (1 - (double) freeSpins / pulls);
        assertThat(perPull / SlotMachine.BET).isBetween(0.92, 0.94);
    }

    @Test
    void aFreeSpinCostsNothingAndPaysItsWin() {
        var wallet = new ChipWallet();
        UUID player = wallet.playerOrNew(null);

        var started = wallet.play(player, SlotMachine.BET, 0, SlotMachine.FREE_SPINS).orElseThrow();
        assertThat(started.free()).isFalse();
        assertThat(started.balance()).isEqualTo(Player.STARTING_CHIPS - SlotMachine.BET);
        assertThat(started.freeSpins()).isEqualTo(5);

        var free = wallet.play(player, SlotMachine.BET, 150, 0).orElseThrow();
        assertThat(free.free()).isTrue();
        assertThat(free.balance()).isEqualTo(Player.STARTING_CHIPS - SlotMachine.BET + 150);
        assertThat(free.freeSpins()).isEqualTo(4);
        assertThat(wallet.freeSpins(player)).isEqualTo(4);
    }

    @Test
    void aBrokePlayerCanStillUseTheirFreeSpins() {
        var wallet = new ChipWallet();
        UUID player = wallet.playerOrNew(null);
        for (int i = 0; i < Player.STARTING_CHIPS / SlotMachine.BET - 1; i++) {
            wallet.play(player, SlotMachine.BET, 0, 0).orElseThrow();
        }
        wallet.play(player, SlotMachine.BET, 0, SlotMachine.FREE_SPINS).orElseThrow();
        assertThat(wallet.balance(player)).isZero();

        assertThat(wallet.play(player, SlotMachine.BET, 0, 0)).isPresent();
        assertThat(wallet.freeSpins(player)).isEqualTo(4);
    }
}
