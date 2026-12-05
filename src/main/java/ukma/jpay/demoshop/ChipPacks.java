package ukma.jpay.demoshop;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** What the casino's cashier sells: packs of play chips, priced per currency like a real price list. */
final class ChipPacks {

    /** Currencies the cashier offers; they show JPay's routing (UAH → LiqPay, EUR → Stripe, USD → both). */
    static final List<String> CURRENCIES = List.of("USD", "EUR", "UAH");

    record Pack(String id, String name, int chips, Map<String, BigDecimal> prices) {

        BigDecimal price(String currency) {
            return prices.get(currency);
        }
    }

    static final List<Pack> ALL = List.of(
            new Pack("handful", "Handful", 100, prices("5.00", "5.00", "200.00")),
            new Pack("stack", "Stack", 500, prices("20.00", "18.00", "800.00")),
            new Pack("high-roller", "High roller", 2000, prices("60.00", "55.00", "2400.00")));

    private ChipPacks() {
    }

    static Optional<Pack> find(String id) {
        return ALL.stream().filter(pack -> pack.id().equals(id)).findFirst();
    }

    private static Map<String, BigDecimal> prices(String usd, String eur, String uah) {
        return Map.of("USD", new BigDecimal(usd), "EUR", new BigDecimal(eur), "UAH", new BigDecimal(uah));
    }
}
