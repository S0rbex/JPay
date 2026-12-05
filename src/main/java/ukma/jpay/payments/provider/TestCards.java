package ukma.jpay.payments.provider;

import ukma.jpay.payments.domain.CardDetails;
import ukma.jpay.payments.domain.ChargeResult;
import ukma.jpay.payments.error.ProviderUnavailableException;

import java.util.List;

/**
 * How the mock providers answer, decided by the card number, the way payment providers' test modes work.
 * The checkout page lists these cards so a demo can show every path.
 */
public final class TestCards {

    public static final String APPROVED = "4242424242424242";
    public static final String DECLINED = "4000000000000002";
    public static final String INSUFFICIENT_FUNDS = "4000000000009995";
    /** Stripe is "down" for this card, so JPay fails over to the merchant's next provider. */
    public static final String STRIPE_UNAVAILABLE = "4000000000000119";

    /** A card shown on the checkout page: its number and what it does. */
    public record TestCard(String number, String effect) {
    }

    public static final List<TestCard> ALL = List.of(
            new TestCard(APPROVED, "Payment succeeds"),
            new TestCard("5555555555554444", "Payment succeeds (Mastercard)"),
            new TestCard(DECLINED, "Card is declined"),
            new TestCard(INSUFFICIENT_FUNDS, "Not enough money on the card"),
            new TestCard(STRIPE_UNAVAILABLE, "Stripe is down, JPay tries the next provider"));

    private TestCards() {
    }

    /** Any other valid card number is approved. */
    static ChargeResult answer(String providerId, CardDetails card) {
        return switch (card.number()) {
            case DECLINED -> ChargeResult.declined("Your card was declined.");
            case INSUFFICIENT_FUNDS -> ChargeResult.declined("Your card doesn't have enough money.");
            case STRIPE_UNAVAILABLE -> {
                if ("stripe".equals(providerId)) {
                    throw new ProviderUnavailableException(providerId, "processing error (test card)");
                }
                yield ChargeResult.approved();
            }
            default -> ChargeResult.approved();
        };
    }
}
