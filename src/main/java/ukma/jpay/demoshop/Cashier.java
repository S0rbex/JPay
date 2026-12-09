package ukma.jpay.demoshop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import ukma.jpay.demoshop.ChipPurchaseEntity.Settlement;
import ukma.jpay.demoshop.JpayCheckoutClient.JpayException;
import ukma.jpay.demoshop.JpayCheckoutClient.Session;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Keeps the chips in line with the money. Whenever a player opens the casino, it asks JPay about their purchases:
 * paid packs are added even if the player never clicked "Back to the shop", and refunded ones are taken back.
 */
@Component
class Cashier {

    private static final Logger log = LoggerFactory.getLogger(Cashier.class);
    /** A card may still be going through right at the deadline, so an unpaid checkout is written off a bit later. */
    private static final Duration EXPIRY_GRACE = Duration.ofMinutes(5);

    private final DemoShopSettings settings;
    private final JpayCheckoutClient jpay;
    private final ChipWallet wallet;

    Cashier(DemoShopSettings settings, JpayCheckoutClient jpay, ChipWallet wallet) {
        this.settings = settings;
        this.jpay = jpay;
        this.wallet = wallet;
    }

    /** One line of news for the player: {@code change} ("+500 chips") may be {@code null}. */
    record Notice(boolean good, String change, String text) {
    }

    List<Notice> settle(UUID playerId) {
        String apiKey = settings.apiKey().orElse(null);
        if (playerId == null || apiKey == null) {
            return List.of();
        }
        List<Notice> news = new ArrayList<>();
        for (UUID paymentId : wallet.unsettled(playerId)) {
            try {
                Session session = jpay.get(apiKey, paymentId);
                boolean expired = "INITIATED".equals(session.status()) && session.expiresAt() != null
                        && Instant.now().isAfter(session.expiresAt().plus(EXPIRY_GRACE));
                wallet.settle(playerId, paymentId, session.status(), expired)
                        .ifPresent(settlement -> {
                            log.info("Demo casino: payment {} is {}: {}", paymentId, session.status(), settlement);
                            news.add(notice(settlement, session.card()));
                        });
            } catch (JpayException e) {
                log.warn("Demo casino: couldn't check payment {}: {}", paymentId, e.getMessage());
                if (!e.isNotFound()) {
                    // JPay is down or refuses the key: the other purchases would fail the same way. Next visit.
                    break;
                }
            }
        }
        return news;
    }

    static Notice notice(Settlement settlement, String card) {
        String pack = ShopFormat.number(settlement.chips()) + " chips";
        return switch (settlement.outcome()) {
            case CREDITED -> new Notice(true, "+" + pack,
                    (card == null ? "" : "paid with " + card + ". ") + "Good luck!");
            case REFUNDED_BEFORE_CREDIT -> new Notice(false, null,
                    "Your payment for " + pack + " was refunded, so they weren't added.");
            case TAKEN_BACK -> {
                int taken = settlement.taken();
                if (taken == 0) {
                    yield new Notice(false, null, "Your payment for " + pack
                            + " was refunded. You'd already played them all, so there was nothing to take back.");
                }
                yield new Notice(false, "−" + ShopFormat.number(taken) + " chips.", taken == settlement.chips()
                        ? "Your payment was refunded, so the casino took them back."
                        : "Your payment for " + pack + " was refunded. You'd already played the rest.");
            }
        };
    }
}
