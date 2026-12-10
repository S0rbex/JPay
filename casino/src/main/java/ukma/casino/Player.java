package ukma.casino;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.SequencedMap;
import java.util.UUID;

/**
 * A player, their chips and the packs they bought. Nobody signs up: the random id in the browser's cookie is the
 * player. {@link ChipWallet} keeps players in memory and lets one thread at a time change them.
 */
class Player {

    /** Chips on the house for a new player. */
    static final int STARTING_CHIPS = 500;

    private final UUID id;
    private int balance = STARTING_CHIPS;
    /** By payment id, oldest first. */
    private final SequencedMap<UUID, ChipPurchase> purchases = new LinkedHashMap<>();

    Player(UUID id) {
        this.id = id;
    }

    /** One spin: the bet goes, the win comes. Changes nothing and returns false when there aren't enough chips. */
    boolean play(int bet, int win) {
        if (balance < bet) {
            return false;
        }
        balance += win - bet;
        return true;
    }

    void add(int chips) {
        balance += chips;
    }

    /** Takes back up to this many chips, never below zero, and returns how many there were to take. */
    int takeBack(int chips) {
        int taken = Math.min(balance, chips);
        balance -= taken;
        return taken;
    }

    void expect(ChipPurchase purchase) {
        purchases.put(purchase.getPaymentId(), purchase);
    }

    ChipPurchase purchase(UUID paymentId) {
        return purchases.get(paymentId);
    }

    /** The latest purchases in these states, newest first. */
    List<ChipPurchase> latest(int limit, List<ChipPurchase.State> states) {
        return purchases.sequencedValues().reversed().stream()
                .filter(purchase -> states.contains(purchase.getState()))
                .limit(limit)
                .toList();
    }

    UUID getId() {
        return id;
    }

    int getBalance() {
        return balance;
    }
}
