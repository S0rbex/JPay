package ukma.jpay.payments.web.page;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Currency;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Small view helpers for Thymeleaf pages, available in templates as {@code ${@ui.…}}:
 * merchant initials and avatar tone, currency symbols, provider logos, amounts, times and short ids.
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

    /** No-break space as the thousands separator, so "1 250.00" never wraps inside a table cell. */
    private static final char GROUPING = '\u00A0';

    private static final DateTimeFormatter SHORT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final Map<String, String> logoCache = new ConcurrentHashMap<>();
    private final ZoneId zone = ZoneId.systemDefault();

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

    /** 1250 → "1 250.00": space between thousands, always two decimals (DESIGN.md 6.6). */
    public String amount(BigDecimal value) {
        if (value == null) {
            return "";
        }
        DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(Locale.ROOT);
        symbols.setGroupingSeparator(GROUPING);
        DecimalFormat format = new DecimalFormat("#,##0.00", symbols);
        return format.format(value.setScale(2, RoundingMode.HALF_UP));
    }

    /** "2026-12-05 14:32" in the server's time zone, for lists. */
    public String time(Instant instant) {
        return instant == null ? "" : SHORT_TIME.format(instant.atZone(zone));
    }

    /** Full ISO time with zone, for {@code title} tooltips. */
    public String isoTime(Instant instant) {
        return instant == null ? "" : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(instant.atZone(zone));
    }

    /** "4242424242424242" → "4242 4242 4242 4242", the way it's printed on a card. */
    public String cardGroups(String digits) {
        return digits == null ? "" : digits.replaceAll("(\\d{4})(?=\\d)", "$1 ");
    }

    /** How long something has been waiting, roughly: "12 min", "2 h 14 min", "3 d 4 h". */
    public String duration(Duration duration) {
        if (duration == null) {
            return "";
        }
        long minutes = Math.max(0, duration.toMinutes());
        if (minutes < 60) {
            return minutes + " min";
        }
        long hours = minutes / 60;
        if (hours < 24) {
            long rest = minutes % 60;
            return rest == 0 ? hours + " h" : hours + " h " + rest + " min";
        }
        long days = hours / 24;
        long restHours = hours % 24;
        return restHours == 0 ? days + " d" : days + " d " + restHours + " h";
    }

    /** First 8 characters of an id ("3f2a9c1e"); the full id goes in a tooltip. */
    public String shortId(UUID id) {
        return id == null ? "" : id.toString().substring(0, 8);
    }

    /** A place in an order: 1 → "1st", 2 → "2nd", 11 → "11th", 22 → "22nd". */
    public String ordinal(int number) {
        int lastTwo = number % 100;
        String suffix = lastTwo >= 11 && lastTwo <= 13 ? "th" : switch (number % 10) {
            case 1 -> "st";
            case 2 -> "nd";
            case 3 -> "rd";
            default -> "th";
        };
        return number + suffix;
    }
}
