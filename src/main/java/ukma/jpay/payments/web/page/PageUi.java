package ukma.jpay.payments.web.page;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.util.Currency;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small view helpers for Thymeleaf pages, available in templates as {@code ${@ui.…}}:
 * merchant initials and avatar tone, currency symbols and provider logos.
 * Pure presentation — no business rules live here.
 */
@Component("ui")
public class PageUi {

    static final int TONES = 6;

    private static final Map<String, String> CURRENCY_SYMBOLS = Map.of(
            "UAH", "₴",
            "USD", "$",
            "EUR", "€",
            "GBP", "£",
            "PLN", "zł",
            "JPY", "¥",
            "CHF", "₣",
            "CZK", "Kč");

    private final Map<String, String> logoCache = new ConcurrentHashMap<>();

    /** "Kyiv Coffee Roasters" → "KC", "Shop" → "SH". */
    public String initials(String name) {
        if (name == null || name.isBlank()) {
            return "?";
        }
        String[] words = name.trim().split("\\s+");
        String initials = words.length > 1
                ? firstLetter(words[0]) + firstLetter(words[1])
                : words[0].substring(0, Math.min(2, words[0].length()));
        return initials.toUpperCase(Locale.ROOT);
    }

    /** Stable colour slot 0..5 for a name, so the same merchant always gets the same avatar colour. */
    public int tone(String name) {
        return name == null ? 0 : Math.floorMod(name.hashCode(), TONES);
    }

    /** "UAH" → "₴"; {@code null} when we have no symbol, so the page shows only the code. */
    public String currencySymbol(String code) {
        return code == null ? null : CURRENCY_SYMBOLS.get(code.toUpperCase(Locale.ROOT));
    }

    /** "UAH" → "Ukrainian Hryvnia"; the code itself when Java doesn't know it. */
    public String currencyName(String code) {
        try {
            return Currency.getInstance(code.toUpperCase(Locale.ROOT)).getDisplayName(Locale.ENGLISH);
        } catch (RuntimeException unknown) {
            return code;
        }
    }

    /**
     * Web path of the provider's logo, or {@code null} so the page falls back to a monogram tile.
     * Looks for a square mark {@code static/img/providers/<id>.svg} first,
     * then a wide wordmark {@code <id>-wordmark.svg}.
     */
    public String providerLogo(String providerId) {
        String path = findLogo(providerId);
        return path.isEmpty() ? null : path;
    }

    /** {@code true} when the provider's logo is a wordmark that already spells the name, so no text label is needed. */
    public boolean providerLogoIsWordmark(String providerId) {
        return findLogo(providerId).endsWith("-wordmark.svg");
    }

    private String findLogo(String providerId) {
        if (providerId == null || !providerId.matches("[a-z0-9-]+")) {
            return "";
        }
        return logoCache.computeIfAbsent(providerId, id -> {
            for (String file : new String[] {id + ".svg", id + "-wordmark.svg"}) {
                if (new ClassPathResource("static/img/providers/" + file).exists()) {
                    return "/img/providers/" + file;
                }
            }
            return "";
        });
    }

    private static String firstLetter(String word) {
        return word.substring(0, 1);
    }
}
