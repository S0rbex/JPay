package ukma.casino;

import org.springframework.stereotype.Service;
import ukma.casino.ChipPurchase.Settlement;
import ukma.casino.ChipPurchase.State;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * The players' chips (play money) and the packs they bought, kept in memory: a demo needs no database, and a
 * restart simply starts everyone over. Every method is {@code synchronized}, so two tabs can't spend or credit
 * the same chips at once.
 *
 * <p>A player is added at their first spin or purchase; until then {@code playerId} is {@code null} and they
 * simply have the chips on the house.
 */
@Service
class ChipWallet {

    /** Plenty for a demo. Past it, the casino forgets the player it saw longest ago, so memory can't run out. */
    static final int MAX_PLAYERS = 10_000;
    /** How many open purchases the cashier checks per visit, so one player can't make it ask JPay thousands. */
    private static final int CHECKS_PER_VISIT = 20;

    /** In access order: the first entry is the player seen longest ago. */
    private final Map<UUID, Player> players = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Player> eldest) {
            return size() > MAX_PLAYERS;
        }
    };

    synchronized int balance(UUID playerId) {
        Player player = playerId == null ? null : players.get(playerId);
        return player == null ? Player.STARTING_CHIPS : player.getBalance();
    }

    /** The given player, or a new one with a fresh id when the casino doesn't know them. */
    synchronized UUID playerOrNew(UUID playerId) {
        if (playerId != null && players.containsKey(playerId)) {
            return playerId;
        }
        Player player = new Player(UUID.randomUUID());
        players.put(player.getId(), player);
        return player.getId();
    }

    /** Plays one spin and returns the new balance, or nothing when the player can't afford the bet. */
    synchronized OptionalInt play(UUID playerId, int bet, int win) {
        Player player = players.get(playerId);
        return player != null && player.play(bet, win) ? OptionalInt.of(player.getBalance()) : OptionalInt.empty();
    }

    /** Notes that this checkout buys this many chips for the player. */
    synchronized void expect(UUID playerId, UUID paymentId, int chips) {
        Player player = players.get(playerId);
        if (player != null) {
            player.expect(new ChipPurchase(paymentId, chips));
        }
    }

    /** Payments whose status at JPay can still change the player's chips: not paid yet, or paid and refundable. */
    synchronized List<UUID> unsettled(UUID playerId) {
        Player player = playerId == null ? null : players.get(playerId);
        if (player == null) {
            return List.of();
        }
        return player.latest(CHECKS_PER_VISIT, List.of(State.WAITING, State.CREDITED)).stream()
                .map(ChipPurchase::getPaymentId)
                .toList();
    }

    /** Credits or takes back the chips of one purchase; nothing when that's done or it isn't this player's. */
    synchronized Optional<Settlement> settle(UUID playerId, UUID paymentId, String paymentStatus, boolean expired) {
        Player player = players.get(playerId);
        ChipPurchase purchase = player == null ? null : player.purchase(paymentId);
        return purchase == null ? Optional.empty() : purchase.settle(player, paymentStatus, expired);
    }
}
