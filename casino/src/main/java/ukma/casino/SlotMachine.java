package ukma.casino;

import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Three reels, nine tech symbols, one bet size. Pays back a bit less than it takes on average (about 93 %),
 * like a real machine, but it's play money.
 */
final class SlotMachine {

    static final int BET = 10;
    static final String GPU = "gpu";
    static final String AWS = "aws";
    static final String DEPLOY = "deploy";
    /** Symbol names; the page draws each from {@code /img/symbols/<name>.svg}. */
    static final List<String> SYMBOLS =
            List.of(GPU, AWS, "go", "rust", "kubernetes", "docker", "java", "linux", DEPLOY);
    /** Three DEPLOY buttons on the line start this many free spins. */
    static final int FREE_SPINS = 5;
    static final int PAIR = 20;

    /** One pull: the three symbols, what it pays, the free spins it starts and how to say it. */
    record Spin(List<String> reels, int win, int freeSpins, String message) {
    }

    private SlotMachine() {
    }

    static Spin spin(RandomGenerator random) {
        List<String> reels = List.of(pick(random), pick(random), pick(random));
        int win = payout(reels);
        int freeSpins = freeSpins(reels);
        return new Spin(reels, win, freeSpins, message(reels, win, freeSpins));
    }

    /**
     * Three GPUs pay 1 000, three AWS clouds 500, three of a mascot 150; three DEPLOYs pay no chips but start
     * free spins. Any two of a kind pay 20.
     */
    static int payout(List<String> reels) {
        String a = reels.get(0);
        String b = reels.get(1);
        String c = reels.get(2);
        if (a.equals(b) && b.equals(c)) {
            return switch (a) {
                case GPU -> 1000;
                case AWS -> 500;
                case DEPLOY -> 0;
                default -> 150;
            };
        }
        if (a.equals(b) || b.equals(c) || a.equals(c)) {
            return PAIR;
        }
        return 0;
    }

    static int freeSpins(List<String> reels) {
        return reels.stream().allMatch(DEPLOY::equals) ? FREE_SPINS : 0;
    }

    private static String message(List<String> reels, int win, int freeSpins) {
        if (freeSpins > 0) {
            return "Deployed! " + freeSpins + " free spins.";
        }
        if (win == 1000) {
            return "Jackpot! Three GPUs pay 1 000 chips.";
        }
        if (win == 500) {
            return "Three AWS clouds pay 500 chips.";
        }
        if (win > PAIR) {
            return "Three of a kind! You win " + win + " chips.";
        }
        if (win == PAIR) {
            return reels.stream().filter(DEPLOY::equals).count() == 2
                    ? "Two DEPLOYs: 20 chips. Three start free spins."
                    : "Two of a kind: 20 chips.";
        }
        return "No luck this time.";
    }

    private static String pick(RandomGenerator random) {
        return SYMBOLS.get(random.nextInt(SYMBOLS.size()));
    }
}
