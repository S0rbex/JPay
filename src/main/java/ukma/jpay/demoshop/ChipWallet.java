package ukma.jpay.demoshop;

import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.SessionScope;

import java.io.Serial;
import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The player's chips, kept in their browser session (play money, gone when the session ends). A new player gets
 * {@value #STARTING_CHIPS} chips on the house to try the machine. Remembers which pack each JPay payment was for,
 * and credits each payment once.
 */
@Component
@SessionScope
class ChipWallet implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** Chips on the house for a new player. */
    static final int STARTING_CHIPS = 500;

    private int balance = STARTING_CHIPS;
    private final Map<UUID, Integer> pending = new HashMap<>();

    synchronized int balance() {
        return balance;
    }

    /** Notes that this checkout buys this many chips, so they can be credited when it's paid. */
    synchronized void expect(UUID paymentId, int chips) {
        pending.put(paymentId, chips);
    }

    /** Adds the chips of a paid checkout; 0 when it was already credited or isn't this player's. */
    synchronized int credit(UUID paymentId) {
        Integer chips = pending.remove(paymentId);
        if (chips == null) {
            return 0;
        }
        balance += chips;
        return chips;
    }

    synchronized boolean take(int chips) {
        if (balance < chips) {
            return false;
        }
        balance -= chips;
        return true;
    }

    synchronized void add(int chips) {
        balance += chips;
    }
}
