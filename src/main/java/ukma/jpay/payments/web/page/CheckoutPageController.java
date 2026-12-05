package ukma.jpay.payments.web.page;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.util.UriComponentsBuilder;
import ukma.jpay.payments.domain.CheckoutSession;
import ukma.jpay.payments.error.CheckoutClosedException;
import ukma.jpay.payments.error.CheckoutNotFoundException;
import ukma.jpay.payments.provider.TestCards;
import ukma.jpay.payments.service.CheckoutService;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

/**
 * The hosted checkout page: the only JPay page a buyer sees. A merchant's server opens a checkout through the API
 * and sends the buyer to {@code /pay/{token}}; the buyer enters a card here and goes back to the shop.
 */
@Controller
@RequestMapping("/pay/{token}")
class CheckoutPageController {

    private final CheckoutService checkoutService;
    private final boolean testMode;
    private final Clock clock;

    CheckoutPageController(CheckoutService checkoutService,
                           @Value("${jpay.checkout.test-mode:true}") boolean testMode) {
        this.checkoutService = checkoutService;
        this.testMode = testMode;
        this.clock = Clock.systemDefaultZone();
    }

    @GetMapping
    String show(@PathVariable String token, Model model) {
        CheckoutSession checkout = checkoutService.find(token);
        CheckoutForm form = new CheckoutForm();
        form.setEmail(checkout.customerEmail());
        if (checkout.card() != null) {
            form.setHolderName(checkout.card().holderName());
        }
        return render(checkout, form, model);
    }

    @PostMapping
    String pay(@PathVariable String token, @Valid @ModelAttribute("form") CheckoutForm form,
               BindingResult binding, Model model) {
        String numberProblem = form.cardNumberProblem();
        if (numberProblem != null) {
            binding.rejectValue("cardNumber", "invalid", numberProblem);
        }
        String expiryProblem = form.expiryProblem(YearMonth.now(clock));
        if (expiryProblem != null) {
            binding.rejectValue("expiry", "expired", expiryProblem);
        }
        if (binding.hasErrors()) {
            form.forgetSecrets();
            return render(checkoutService.find(token), form, model);
        }
        try {
            checkoutService.pay(token, form.getEmail(), form.toCard());
        } catch (CheckoutClosedException closed) {
            // Paid in another tab or past its deadline: the page below says which.
        }
        return "redirect:/pay/{token}";
    }

    @ExceptionHandler(CheckoutNotFoundException.class)
    String missing(HttpServletResponse response) {
        response.setStatus(HttpServletResponse.SC_NOT_FOUND);
        return "checkout/missing";
    }

    private String render(CheckoutSession checkout, CheckoutForm form, Model model) {
        String state = state(checkout, clock.instant());
        model.addAttribute("checkout", checkout);
        model.addAttribute("form", form);
        model.addAttribute("state", state);
        model.addAttribute("pageTitle", "Pay " + checkout.merchantName());
        model.addAttribute("backUrl", backUrl(checkout));
        model.addAttribute("testCards", testMode && "open".equals(state) ? TestCards.ALL : List.of());
        return "checkout/pay";
    }

    /** open, succeeded, processing, refunded, failed or expired. */
    static String state(CheckoutSession checkout, Instant now) {
        if (checkout.isExpired(now)) {
            return "expired";
        }
        return switch (checkout.status()) {
            case INITIATED -> "open";
            case PROCESSING -> "processing";
            case SUCCEEDED -> "succeeded";
            case REFUNDED -> "refunded";
            case FAILED -> "failed";
        };
    }

    /** The shop's return address with the payment id, so the shop knows which order to check. */
    static String backUrl(CheckoutSession checkout) {
        return UriComponentsBuilder.fromUriString(checkout.returnUrl())
                .queryParam("payment_id", checkout.paymentId())
                .build()
                .toUriString();
    }
}
