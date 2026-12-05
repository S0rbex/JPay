package ukma.jpay.demoshop;

import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Three reels, six symbols, one bet size. Pays back a bit less than it takes on average (about 93 %),
 * like a real machine, but it's play money.
 */
final class SlotMachine {

    static final int BET = 10;
    static final String CHERRY = "cherry";
    static final String SEVEN = "seven";
    static final String DIAMOND = "diamond";
    /** Symbol names; the page draws each from {@code /img/casino/symbols.svg#<name>}. */
    static final List<String> SYMBOLS = List.of(CHERRY, "lemon", "bell", "star", DIAMOND, SEVEN);

    /** One pull: the three symbols, what it pays and how to say it. */
    record Spin(List<String> reels, int win, String message) {
    }

    private SlotMachine() {
    }

    static Spin spin(RandomGenerator random) {
        List<String> reels = List.of(pick(random), pick(random), pick(random));
        int win = payout(reels);
        return new Spin(reels, win, message(reels, win));
    }

    /** 7 7 7 pays 500, three diamonds 200, any other three 100, any two the bet back. */
    static int payout(List<String> reels) {
        String a = reels.get(0);
        String b = reels.get(1);
        String c = reels.get(2);
        if (a.equals(b) && b.equals(c)) {
            return switch (a) {
                case SEVEN -> 500;
                case DIAMOND -> 200;
                default -> 100;
            };
        }
        if (a.equals(b) || b.equals(c) || a.equals(c)) {
            return BET;
        }
        return 0;
    }

    private static String message(List<String> reels, int win) {
        if (win == 500) {
            return "Jackpot! Three sevens pay 500 chips.";
        }
        if (win > BET) {
            return "Three of a kind! You win " + win + " chips.";
        }
        if (win == BET) {
            return "Two of a kind: your " + BET + " chips back.";
        }
        return reels.contains(CHERRY) ? "So close. The cherry likes you." : "No luck this time.";
    }

    private static String pick(RandomGenerator random) {
        return SYMBOLS.get(random.nextInt(SYMBOLS.size()));
    }
}
