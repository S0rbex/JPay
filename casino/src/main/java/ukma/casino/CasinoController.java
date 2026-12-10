package ukma.casino;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import ukma.casino.ChipPacks.Pack;
import ukma.casino.JpayClient.JpayException;
import ukma.casino.JpayClient.OpenRequest;
import ukma.casino.JpayClient.Session;
import ukma.casino.SlotMachine.Spin;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * The casino's pages. Buying chips works like any shop with a hosted checkout: the casino's server opens a
 * checkout at JPay, the player pays on JPay's page, and the casino asks JPay how it ended before it adds the
 * chips (see {@link Cashier}).
 */
@Controller
class CasinoController {

    private static final Logger log = LoggerFactory.getLogger(CasinoController.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    /** What the reels show before the first spin: each reel's symbol above, on and below the pay line. */
    private static final List<List<String>> START_REELS = List.of(
            List.of("rust", "go", "deploy"),
            List.of("docker", "gpu", "java"),
            List.of("linux", "kubernetes", "aws"));

    private final JpayClient jpay;
    private final ChipWallet wallet;
    private final Cashier cashier;
    private final String casinoName;

    CasinoController(JpayClient jpay, ChipWallet wallet, Cashier cashier,
                     @Value("${casino.name:Deep Stack Casino}") String casinoName) {
        this.jpay = jpay;
        this.wallet = wallet;
        this.cashier = cashier;
        this.casinoName = casinoName;
    }

    /** For the page's banner: the casino's name, and where JPay's staff pages are. */
    @ModelAttribute
    void banner(Model model) {
        model.addAttribute("casinoName", casinoName);
        model.addAttribute("jpayUrl", jpay.publicUrl());
    }

    @GetMapping("/")
    String casino(@CookieValue(name = PlayerCookie.NAME, required = false) String cookie, Model model) {
        UUID playerId = PlayerCookie.parse(cookie);
        model.addAttribute("notices", cashier.settle(playerId));
        model.addAttribute("packs", ChipPacks.ALL);
        model.addAttribute("currencies", ChipPacks.CURRENCIES);
        model.addAttribute("connected", jpay.connected());
        model.addAttribute("balance", wallet.balance(playerId));
        model.addAttribute("freeSpins", wallet.freeSpins(playerId));
        model.addAttribute("bet", SlotMachine.BET);
        model.addAttribute("startingChips", Player.STARTING_CHIPS);
        model.addAttribute("symbolNames", String.join(" ", SlotMachine.SYMBOLS));
        model.addAttribute("startReels", START_REELS);
        if (!model.containsAttribute("currency")) {
            model.addAttribute("currency", "USD");
        }
        if (!model.containsAttribute("pack")) {
            model.addAttribute("pack", "stack");
        }
        return "casino";
    }

    /** Buy a pack of chips: open a JPay checkout and send the player to it. */
    @PostMapping("/checkout")
    String buyChips(@RequestParam(required = false) String pack, @RequestParam(required = false) String currency,
                    @CookieValue(name = PlayerCookie.NAME, required = false) String cookie,
                    HttpServletRequest request, HttpServletResponse response, RedirectAttributes redirect) {
        String code = ChipPacks.CURRENCIES.contains(currency) ? currency : "USD";
        redirect.addFlashAttribute("currency", code);
        Pack chosen = ChipPacks.find(pack).orElse(null);
        if (chosen == null) {
            redirect.addFlashAttribute("problem", "Pick a pack of chips first.");
            return "redirect:/";
        }
        redirect.addFlashAttribute("pack", chosen.id());
        if (!jpay.connected()) {
            redirect.addFlashAttribute("problem", "The cashier isn't connected to JPay yet, so it can't sell chips.");
            return "redirect:/";
        }

        String reference = "chips-" + (1000 + RANDOM.nextInt(9000));
        String description = CasinoFormat.number(chosen.chips()) + " chips (" + chosen.name() + ")";
        String returnUrl = ServletUriComponentsBuilder.fromContextPath(request).path("/return").toUriString();
        try {
            Session session = jpay.open(new OpenRequest(chosen.price(code), code, reference, description, returnUrl));
            UUID playerId = wallet.playerOrNew(PlayerCookie.parse(cookie));
            wallet.expect(playerId, session.paymentId(), chosen.chips());
            PlayerCookie.write(playerId, request, response);
            log.info("{} for {} {} goes to JPay checkout {}", reference, chosen.price(code), code,
                    session.paymentId());
            return "redirect:" + session.url();
        } catch (JpayException e) {
            log.warn("Couldn't open a checkout: {}", e.getMessage());
            redirect.addFlashAttribute("problem", e.getMessage());
            return "redirect:/";
        }
    }

    /**
     * The player is back from JPay. The casino doesn't trust the redirect: it asks JPay how the payment ended.
     * Here it only explains why there are no chips yet; the casino page itself adds or takes back chips.
     */
    @GetMapping("/return")
    String back(@RequestParam(name = "payment_id", required = false) UUID paymentId, RedirectAttributes redirect) {
        if (paymentId == null || !jpay.connected()) {
            return "redirect:/";
        }
        try {
            Session session = jpay.get(paymentId);
            if (ChipPacks.CURRENCIES.contains(session.currency())) {
                redirect.addFlashAttribute("currency", session.currency());
            }
            switch (session.status()) {
                case "SUCCEEDED", "REFUNDED" -> {
                    // The casino page settles these and says what changed.
                }
                case "PROCESSING" -> redirect.addFlashAttribute("problem",
                        "Your bank is still confirming the payment. Come back in a minute for your chips.");
                case "INITIATED" -> {
                    redirect.addFlashAttribute("problem", session.lastError() != null
                            ? "No chips yet: " + session.lastError()
                            : "No chips yet: you left the payment page before paying.");
                    redirect.addFlashAttribute("retryUrl", session.url());
                }
                default -> redirect.addFlashAttribute("problem",
                        "This payment didn't go through, so no chips for it.");
            }
        } catch (JpayException e) {
            redirect.addFlashAttribute("problem", e.getMessage());
        }
        return "redirect:/";
    }

    /** What a spin answers to the page script. */
    record SpinResult(boolean ok, List<String> reels, int win, int balance, boolean free, int freeSpins,
                      int freeSpinsWon, String message) {
    }

    @PostMapping("/spin")
    @ResponseBody
    SpinResult spin(@CookieValue(name = PlayerCookie.NAME, required = false) String cookie,
                    HttpServletRequest request, HttpServletResponse response) {
        UUID playerId = wallet.playerOrNew(PlayerCookie.parse(cookie));
        PlayerCookie.write(playerId, request, response);
        Spin spin = SlotMachine.spin(RANDOM);
        Optional<ChipWallet.Played> played = wallet.play(playerId, SlotMachine.BET, spin.win(), spin.freeSpins());
        if (played.isEmpty()) {
            return new SpinResult(false, List.of(), 0, wallet.balance(playerId), false, 0, 0,
                    "You need " + SlotMachine.BET + " chips to spin. Buy a pack at the cashier.");
        }
        ChipWallet.Played after = played.get();
        return new SpinResult(true, spin.reels(), spin.win(), after.balance(), after.free(), after.freeSpins(),
                spin.freeSpins(), spin.message());
    }

    static String money(BigDecimal amount, String currency) {
        if (amount == null) {
            return "";
        }
        DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(Locale.ROOT);
        symbols.setGroupingSeparator(' ');
        String figure = new DecimalFormat("#,##0.00", symbols).format(amount.setScale(2, RoundingMode.HALF_UP));
        return switch (currency) {
            case "USD" -> "$" + figure;
            case "EUR" -> "€" + figure;
            case "UAH" -> figure + " ₴";
            default -> figure + " " + currency;
        };
    }
}
