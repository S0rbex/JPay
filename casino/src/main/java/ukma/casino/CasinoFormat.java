package ukma.casino;

import org.springframework.stereotype.Component;
import ukma.casino.ChipPacks.Pack;

import java.math.BigDecimal;
import java.util.Locale;

/** Formatting for the casino's templates ({@code @casino.price(pack, 'USD')}). */
@Component("casino")
class CasinoFormat {

    public String money(BigDecimal amount, String currency) {
        return CasinoController.money(amount, currency);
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
