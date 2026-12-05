package ukma.jpay.demoshop;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

class SlotMachineTest {

    @Test
    void threeSevensPayTheJackpot() {
        assertThat(SlotMachine.payout(List.of("seven", "seven", "seven"))).isEqualTo(500);
    }

    @Test
    void threeDiamondsPay200AndAnyOtherThree100() {
        assertThat(SlotMachine.payout(List.of("diamond", "diamond", "diamond"))).isEqualTo(200);
        assertThat(SlotMachine.payout(List.of("cherry", "cherry", "cherry"))).isEqualTo(100);
        assertThat(SlotMachine.payout(List.of("bell", "bell", "bell"))).isEqualTo(100);
    }

    @Test
    void anyTwoGiveTheBetBack() {
        assertThat(SlotMachine.payout(List.of("lemon", "lemon", "star"))).isEqualTo(SlotMachine.BET);
        assertThat(SlotMachine.payout(List.of("star", "lemon", "lemon"))).isEqualTo(SlotMachine.BET);
        assertThat(SlotMachine.payout(List.of("lemon", "star", "lemon"))).isEqualTo(SlotMachine.BET);
    }

    @Test
    void threeDifferentPayNothing() {
        assertThat(SlotMachine.payout(List.of("cherry", "lemon", "bell"))).isZero();
    }

    @Test
    void aSpinShowsThreeKnownSymbolsAndMatchesItsPayout() {
        var random = new SplittableRandom(42);
        for (int i = 0; i < 1_000; i++) {
            var spin = SlotMachine.spin(random);
            assertThat(spin.reels()).hasSize(3).allMatch(SlotMachine.SYMBOLS::contains);
            assertThat(spin.win()).isEqualTo(SlotMachine.payout(spin.reels()));
            assertThat(spin.message()).isNotBlank();
        }
    }

    /** Over every possible pull the machine pays back 2000 of every 2160 chips bet: about 93 %. */
    @Test
    void paysBackAboutNinetyThreePercent() {
        int paid = 0;
        int pulls = 0;
        for (String a : SlotMachine.SYMBOLS) {
            for (String b : SlotMachine.SYMBOLS) {
                for (String c : SlotMachine.SYMBOLS) {
                    paid += SlotMachine.payout(List.of(a, b, c));
                    pulls++;
                }
            }
        }
        assertThat(paid).isEqualTo(2000);
        assertThat(pulls * SlotMachine.BET).isEqualTo(2160);
    }
}
