package ukma.jpay.demoshop;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import ukma.jpay.demoshop.ChipPacks.Pack;
import ukma.jpay.demoshop.JpayCheckoutClient.JpayException;
import ukma.jpay.demoshop.JpayCheckoutClient.OpenRequest;
import ukma.jpay.demoshop.JpayCheckoutClient.Session;
import ukma.jpay.demoshop.SlotMachine.Spin;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The demo casino. Buying chips works like any shop with a hosted checkout: the casino's server opens a checkout
 * at JPay, the player pays on JPay's page, comes back here, and the casino asks JPay how it ended before it
 * adds the chips.
 */
@Controller
@RequestMapping("/shop")
class DemoShopController {

    private static final Logger log = LoggerFactory.getLogger(DemoShopController.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    /** What the reels show before the first spin: each reel's symbol above, on and below the pay line. */
    private static final List<List<String>> START_REELS = List.of(
            List.of("star", "cherry", "lemon"),
            List.of("bell", "seven", "diamond"),
            List.of("lemon", "cherry", "star"));

    private final DemoShopSettings settings;
    private final JpayCheckoutClient jpay;
    private final ChipWallet wallet;
    private final String shopName;

    DemoShopController(DemoShopSettings settings, JpayCheckoutClient jpay, ChipWallet wallet,
                       @Value("${jpay.demo-shop.name:Vyshnia Casino}") String shopName) {
        this.settings = settings;
        this.jpay = jpay;
        this.wallet = wallet;
        this.shopName = shopName;
    }

    @GetMapping
    String casino(Model model) {
        model.addAttribute("shopName", shopName);
        model.addAttribute("packs", ChipPacks.ALL);
        model.addAttribute("currencies", ChipPacks.CURRENCIES);
        model.addAttribute("connected", settings.apiKey().isPresent());
        model.addAttribute("balance", wallet.balance());
        model.addAttribute("bet", SlotMachine.BET);
        model.addAttribute("startingChips", ChipWallet.STARTING_CHIPS);
        model.addAttribute("symbolNames", String.join(" ", SlotMachine.SYMBOLS));
        model.addAttribute("startReels", START_REELS);
        if (!model.containsAttribute("currency")) {
            model.addAttribute("currency", "USD");
        }
        if (!model.containsAttribute("pack")) {
            model.addAttribute("pack", "stack");
        }
        return "shop/index";
    }

    /** Buy a pack of chips: open a JPay checkout and send the player to it. */
    @PostMapping("/checkout")
    String buyChips(@RequestParam(required = false) String pack, @RequestParam(required = false) String currency,
                    HttpServletRequest request, RedirectAttributes redirect) {
        String code = ChipPacks.CURRENCIES.contains(currency) ? currency : "USD";
        redirect.addFlashAttribute("currency", code);
        Pack chosen = ChipPacks.find(pack).orElse(null);
        if (chosen == null) {
            redirect.addFlashAttribute("problem", "Pick a pack of chips first.");
            return "redirect:/shop";
        }
        redirect.addFlashAttribute("pack", chosen.id());
        var apiKey = settings.apiKey();
        if (apiKey.isEmpty()) {
            redirect.addFlashAttribute("problem", "The cashier isn't connected to JPay yet, so it can't sell chips.");
            return "redirect:/shop";
        }

        String reference = "chips-" + (1000 + RANDOM.nextInt(9000));
        String description = ShopFormatSupport.chips(chosen.chips()) + " chips (" + chosen.name() + ")";
        String returnUrl = ServletUriComponentsBuilder.fromContextPath(request).path("/shop/return").toUriString();
        try {
            Session session = jpay.open(apiKey.get(),
                    new OpenRequest(chosen.price(code), code, reference, description, returnUrl));
            wallet.expect(session.paymentId(), chosen.chips());
            log.info("Demo casino: {} for {} {} goes to JPay checkout {}", reference, chosen.price(code), code,
                    session.paymentId());
            return "redirect:" + session.url();
        } catch (JpayException e) {
            log.warn("Demo casino: couldn't open a checkout: {}", e.getMessage());
            redirect.addFlashAttribute("problem", e.getMessage());
            return "redirect:/shop";
        }
    }

    /**
     * The player is back from JPay. The casino doesn't trust the redirect: it asks JPay how the payment ended
     * and adds the chips only for a succeeded one, once.
     */
    @GetMapping("/return")
    String back(@RequestParam(name = "payment_id", required = false) UUID paymentId, RedirectAttributes redirect) {
        var apiKey = settings.apiKey();
        if (paymentId == null || apiKey.isEmpty()) {
            return "redirect:/shop";
        }
        try {
            Session session = jpay.get(apiKey.get(), paymentId);
            if (ChipPacks.CURRENCIES.contains(session.currency())) {
                redirect.addFlashAttribute("currency", session.currency());
            }
            switch (session.status()) {
                case "SUCCEEDED" -> {
                    int chips = wallet.credit(paymentId);
                    if (chips > 0) {
                        redirect.addFlashAttribute("credited", chips);
                        redirect.addFlashAttribute("paidWith", session.card());
                    }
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
                        "This payment is " + session.status().toLowerCase(Locale.ROOT) + ", so no chips for it.");
            }
        } catch (JpayException e) {
            redirect.addFlashAttribute("problem", e.getMessage());
        }
        return "redirect:/shop";
    }

    /** What a spin answers to the page script. */
    record SpinResult(boolean ok, List<String> reels, int win, int balance, String message) {
    }

    @PostMapping("/spin")
    @ResponseBody
    SpinResult spin() {
        if (!wallet.take(SlotMachine.BET)) {
            return new SpinResult(false, List.of(), 0, wallet.balance(),
                    "You need " + SlotMachine.BET + " chips to spin. Buy a pack at the cashier.");
        }
        Spin spin = SlotMachine.spin(RANDOM);
        wallet.add(spin.win());
        return new SpinResult(true, spin.reels(), spin.win(), wallet.balance(), spin.message());
    }

    @GetMapping("/settings")
    String settingsPage(Model model) {
        model.addAttribute("shopName", shopName);
        model.addAttribute("apiBaseUrl", jpay.baseUrl());
        settings.apiKey().ifPresent(key -> model.addAttribute("keyHint", DemoShopSettings.hint(key)));
        return "shop/settings";
    }

    @PostMapping("/settings")
    String connect(@RequestParam String apiKey, RedirectAttributes redirect) {
        if (!apiKey.trim().matches("jpay_sk_[A-Za-z0-9_-]{20,100}")) {
            redirect.addFlashAttribute("problem",
                    "That doesn't look like a JPay key. It starts with jpay_sk_ and is about 50 characters long.");
            return "redirect:/shop/settings";
        }
        settings.connect(apiKey);
        redirect.addFlashAttribute("saved", true);
        return "redirect:/shop/settings";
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

    /** Shared number formatting for the controller and {@link ShopFormat}. */
    static final class ShopFormatSupport {
        private ShopFormatSupport() {
        }

        static String chips(int chips) {
            return String.format(Locale.ROOT, "%,d", chips).replace(',', ' ');
        }
    }
}
