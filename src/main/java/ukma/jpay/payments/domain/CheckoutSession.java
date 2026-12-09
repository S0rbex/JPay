package ukma.jpay.payments.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A payment a merchant asked JPay to collect from a buyer on the hosted checkout page ({@code /pay/{token}}).
 * The payment starts INITIATED and stays so until a card goes through; declined cards are recorded as attempts.
 *
 * @param token         secret part of the checkout link; whoever has it can pay
 * @param returnUrl     where the buyer goes back to on the merchant's site
 * @param card          the last card the buyer used, or {@code null} before the first try
 * @param lastError     why the last try didn't go through, or {@code null}
 * @param cardDeclined  the last error is about the card, so another card may work
 */
public record CheckoutSession(
        UUID paymentId,
        String token,
        UUID merchantId,
        String merchantName,
        BigDecimal amount,
        String currency,
        String merchantReference,
        String description,
        String returnUrl,
        TransactionStatus status,
        String providerId,
        String customerEmail,
        CardSummary card,
        String lastError,
        boolean cardDeclined,
        Instant createdAt,
        Instant expiresAt,
        Instant completedAt) {

    /** The link is past its deadline and nobody paid. */
    public boolean isExpired(Instant now) {
        return status == TransactionStatus.INITIATED && now.isAfter(expiresAt);
    }

    /** The buyer can still pay. */
    public boolean isOpen(Instant now) {
        return status == TransactionStatus.INITIATED && !isExpired(now);
    }
}
