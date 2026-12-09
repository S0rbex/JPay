package ukma.jpay.demoshop;

import org.springframework.stereotype.Component;
import ukma.jpay.demoshop.ChipPacks.Pack;

import java.math.BigDecimal;
import java.util.Locale;

/** Formatting for the casino's templates ({@code @shop.price(pack, 'USD')}). */
@Component("shop")
class ShopFormat {

    public String money(BigDecimal amount, String currency) {
        return DemoShopController.money(amount, currency);
    }

    public String price(Pack pack, String currency) {
        return money(pack.price(currency), currency);
    }

    /** 2000 → "2 000". */
    public String chips(int chips) {
        return number(chips);
    }

    static String number(int chips) {
        return String.format(Locale.ROOT, "%,d", chips).replace(',', ' ');
    }
}
