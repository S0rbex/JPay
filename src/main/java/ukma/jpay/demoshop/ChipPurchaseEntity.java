package ukma.jpay.demoshop;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** A pack of chips a player went to pay for, and what the casino has done about it so far. */
@Entity
@Table(name = "demo_shop_purchases", indexes = @Index(name = "idx_demo_shop_purchases_player", columnList = "player_id"))
class ChipPurchaseEntity {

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

    @Id
    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "player_id", nullable = false, updatable = false)
    private UUID playerId;

    @Column(nullable = false, updatable = false)
    private int chips;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private State state = State.WAITING;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ChipPurchaseEntity() {
    }

    ChipPurchaseEntity(UUID paymentId, UUID playerId, int chips, Instant createdAt) {
        this.paymentId = paymentId;
        this.playerId = playerId;
        this.chips = chips;
        this.createdAt = createdAt;
    }

    /**
     * Brings the player's chips in line with the payment's status at JPay. Asking again with the same status
     * changes nothing, so a pack is credited once and taken back once.
     *
     * @param expired nobody paid and the checkout link no longer works
     */
    Optional<Settlement> settle(PlayerEntity player, String paymentStatus, boolean expired) {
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
