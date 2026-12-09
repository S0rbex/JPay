package ukma.jpay.demoshop;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ukma.jpay.demoshop.ChipPurchaseEntity.Settlement;
import ukma.jpay.demoshop.ChipPurchaseEntity.State;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

/**
 * The players' chips (play money) and the packs they bought. Kept in the casino's own tables, not in the web
 * session: the casino shares its session with JPay's staff pages, so logging out there would empty the wallet.
 *
 * <p>A player is saved at their first spin or purchase; until then {@code playerId} is {@code null} and they
 * simply have the chips on the house.
 */
@Service
class ChipWallet {

    private final PlayerRepository players;
    private final ChipPurchaseRepository purchases;

    ChipWallet(PlayerRepository players, ChipPurchaseRepository purchases) {
        this.players = players;
        this.purchases = purchases;
    }

    @Transactional(readOnly = true)
    int balance(UUID playerId) {
        return Optional.ofNullable(playerId).flatMap(players::findById)
                .map(PlayerEntity::getBalance)
                .orElse(PlayerEntity.STARTING_CHIPS);
    }

    /** The given player, or a new one with a fresh id when the casino doesn't know them. */
    @Transactional
    UUID playerOrNew(UUID playerId) {
        if (playerId != null && players.existsById(playerId)) {
            return playerId;
        }
        return players.save(new PlayerEntity(UUID.randomUUID(), Instant.now())).getId();
    }

    /** Plays one spin and returns the new balance, or nothing when the player can't afford the bet. */
    @Transactional
    OptionalInt play(UUID playerId, int bet, int win) {
        PlayerEntity player = players.findForUpdate(playerId).orElseThrow();
        return player.play(bet, win) ? OptionalInt.of(player.getBalance()) : OptionalInt.empty();
    }

    /** Notes that this checkout buys this many chips for the player. */
    @Transactional
    void expect(UUID playerId, UUID paymentId, int chips) {
        purchases.save(new ChipPurchaseEntity(paymentId, playerId, chips, Instant.now()));
    }

    /**
     * Payments whose status at JPay can still change the player's chips: not paid yet, or paid and refundable.
     * The latest 20, so one player can't make the casino ask JPay about thousands of them.
     */
    @Transactional(readOnly = true)
    List<UUID> unsettled(UUID playerId) {
        return purchases.findTop20ByPlayerIdAndStateInOrderByCreatedAtDesc(playerId,
                        Set.of(State.WAITING, State.CREDITED)).stream()
                .map(ChipPurchaseEntity::getPaymentId)
                .toList();
    }

    /** Credits or takes back the chips of one purchase; nothing when that's done or it isn't this player's. */
    @Transactional
    Optional<Settlement> settle(UUID playerId, UUID paymentId, String paymentStatus, boolean expired) {
        return players.findForUpdate(playerId)
                .flatMap(player -> purchases.findByPaymentIdAndPlayerId(paymentId, playerId)
                        .flatMap(purchase -> purchase.settle(player, paymentStatus, expired)));
    }
}
