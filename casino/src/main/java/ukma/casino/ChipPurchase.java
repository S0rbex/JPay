package ukma.casino;

import java.util.Optional;
import java.util.UUID;

/** A pack of chips a player went to pay for, and what the casino has done about it so far. */
class ChipPurchase {

    enum State {
        /** Not paid yet, as far as the casino knows. */
        WAITING,
        /** Paid, and the chips are with the player. */
        CREDITED,
        /** The money went back, and so did the chips. Final. */
        REFUNDED,
        /** Never paid: failed, or the link expired. Final. */
        CLOSED
    }

    /** What changed for the player. */
    enum Outcome { CREDITED, TAKEN_BACK, REFUNDED_BEFORE_CREDIT }

    /**
     * @param chips size of the pack
     * @param taken chips taken back after a refund; less than {@code chips} when the player has lost some
     */
    record Settlement(Outcome outcome, int chips, int taken) {
    }

    private final UUID paymentId;
    private final int chips;
    private State state = State.WAITING;

    ChipPurchase(UUID paymentId, int chips) {
        this.paymentId = paymentId;
        this.chips = chips;
    }

    /**
     * Brings the player's chips in line with the payment's status at JPay. Asking again with the same status
     * changes nothing, so a pack is credited once and taken back once.
     *
     * @param expired nobody paid and the checkout link no longer works
     */
    Optional<Settlement> settle(Player player, String paymentStatus, boolean expired) {
        if (state == State.WAITING) {
            switch (paymentStatus) {
                case "SUCCEEDED" -> {
                    state = State.CREDITED;
                    player.add(chips);
                    return Optional.of(new Settlement(Outcome.CREDITED, chips, 0));
                }
                case "REFUNDED" -> {
                    state = State.REFUNDED;
                    return Optional.of(new Settlement(Outcome.REFUNDED_BEFORE_CREDIT, chips, 0));
                }
                case "FAILED" -> state = State.CLOSED;
                default -> {
                    if (expired) {
                        state = State.CLOSED;
                    }
                }
            }
        } else if (state == State.CREDITED && "REFUNDED".equals(paymentStatus)) {
            state = State.REFUNDED;
            return Optional.of(new Settlement(Outcome.TAKEN_BACK, chips, player.takeBack(chips)));
        }
        return Optional.empty();
    }

    UUID getPaymentId() {
        return paymentId;
    }

    State getState() {
        return state;
    }
}
