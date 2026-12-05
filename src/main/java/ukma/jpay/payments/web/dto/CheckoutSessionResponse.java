package ukma.jpay.payments.web.dto;

import ukma.jpay.payments.domain.CheckoutSession;
import ukma.jpay.payments.domain.TransactionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * A checkout as the merchant's server sees it.
 *
 * @param url  the page to send the buyer to
 * @param card the card that paid, masked ("Visa •••• 4242"), or {@code null}
 */
public record CheckoutSessionResponse(
        UUID paymentId,
        TransactionStatus status,
        BigDecimal amount,
        String currency,
        String merchantReference,
        String description,
        String url,
        String returnUrl,
        String customerEmail,
        String card,
        String lastError,
        Instant createdAt,
        Instant expiresAt,
        Instant completedAt) {

    public static CheckoutSessionResponse from(CheckoutSession session, String url) {
        return new CheckoutSessionResponse(
                session.paymentId(),
                session.status(),
                session.amount(),
                session.currency(),
                session.merchantReference(),
                session.description(),
                url,
                session.returnUrl(),
                session.customerEmail(),
                session.card() == null ? null : session.card().label(),
                session.lastError(),
                session.createdAt(),
                session.expiresAt(),
                session.completedAt());
    }
}
