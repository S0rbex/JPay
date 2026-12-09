package ukma.jpay.demoshop;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** A player and their chips. Nobody signs up: the random id in the browser's cookie is the player. */
@Entity
@Table(name = "demo_shop_players")
class PlayerEntity {

    /** Chips on the house for a new player. */
    static final int STARTING_CHIPS = 500;

    @Id
    private UUID id;

    @Column(nullable = false)
    private int balance;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected PlayerEntity() {
    }

    PlayerEntity(UUID id, Instant createdAt) {
        this.id = id;
        this.balance = STARTING_CHIPS;
        this.createdAt = createdAt;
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

    UUID getId() {
        return id;
    }

    int getBalance() {
        return balance;
    }
}
