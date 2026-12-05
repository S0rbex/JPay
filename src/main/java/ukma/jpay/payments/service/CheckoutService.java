package ukma.jpay.payments.service;

import ukma.jpay.payments.domain.CardDetails;
import ukma.jpay.payments.domain.CheckoutSession;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Hosted checkout: a merchant's server opens a session, the buyer pays on JPay's page ({@code /pay/{token}}),
 * and JPay routes the card to the merchant's providers.
 */
public interface CheckoutService {

    /**
     * Creates an INITIATED payment for the merchant and a checkout link for it.
     *
     * @throws ukma.jpay.payments.error.UnsupportedCurrencyException when none of the merchant's providers takes
     *                                                              the currency
     */
    CheckoutSession open(UUID merchantId, BigDecimal amount, String currency, String merchantReference,
                         String description, String returnUrl);

    /** The checkout behind a link. */
    CheckoutSession find(String token);

    /** A merchant's own checkout; another merchant's payment is reported as not found. */
    CheckoutSession findForMerchant(UUID merchantId, UUID paymentId);

    /** Checkouts of the given payments, keyed by payment id; payments made through the API have none. */
    Map<UUID, CheckoutSession> findByPaymentIds(Collection<UUID> paymentIds);

    /**
     * Charges the buyer's card. Tries the merchant's providers that accept the currency in priority order:
     * an unreachable provider is skipped, a decline stops and lets the buyer try another card.
     * Every try is recorded as an attempt with the card's brand and last four digits.
     *
     * @return the checkout after the try: SUCCEEDED, PROCESSING (provider answers later) or still INITIATED with
     * {@link CheckoutSession#lastError()} saying why
     * @throws ukma.jpay.payments.error.CheckoutClosedException when it is already paid or expired
     */
    CheckoutSession pay(String token, String customerEmail, CardDetails card);
}
