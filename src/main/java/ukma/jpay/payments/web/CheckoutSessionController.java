package ukma.jpay.payments.web;

import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.UriComponentsBuilder;
import ukma.jpay.payments.domain.CheckoutSession;
import ukma.jpay.payments.service.CheckoutService;
import ukma.jpay.payments.web.dto.CheckoutSessionResponse;
import ukma.jpay.payments.web.dto.CreateCheckoutSessionRequest;
import ukma.jpay.security.MerchantPrincipal;

import java.net.URI;
import java.util.UUID;

/**
 * Called by a merchant's server with its secret key ({@code Authorization: Bearer jpay_sk_…}):
 * open a checkout, send the buyer to its {@code url}, and later check how it ended.
 */
@RestController
@RequestMapping("/api/v1/checkout/sessions")
public class CheckoutSessionController {

    private final CheckoutService checkoutService;
    private final String publicUrl;

    /**
     * @param publicUrl where buyers' browsers reach JPay ({@code jpay.public-url}, e.g. http://localhost:8080).
     *                  Needed when merchants call JPay at an internal address (http://app:8080 inside Docker),
     *                  which a browser can't open. Blank: the address the merchant called.
     */
    public CheckoutSessionController(CheckoutService checkoutService,
                                     @Value("${jpay.public-url:}") String publicUrl) {
        this.checkoutService = checkoutService;
        this.publicUrl = publicUrl.strip().replaceAll("/+$", "");
    }

    @PostMapping
    public ResponseEntity<CheckoutSessionResponse> open(@AuthenticationPrincipal MerchantPrincipal merchant,
                                                        @RequestBody @Valid CreateCheckoutSessionRequest request) {
        CheckoutSession session = checkoutService.open(merchant.merchantId(), request.amount(), request.currency(),
                request.merchantReference(), request.description(), request.returnUrl());
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{paymentId}")
                .buildAndExpand(session.paymentId())
                .toUri();
        return ResponseEntity.created(location).body(CheckoutSessionResponse.from(session, payUrl(session)));
    }

    /** Ask this after the buyer comes back: the redirect alone doesn't prove the payment went through. */
    @GetMapping("/{paymentId}")
    public CheckoutSessionResponse get(@AuthenticationPrincipal MerchantPrincipal merchant,
                                       @PathVariable UUID paymentId) {
        CheckoutSession session = checkoutService.findForMerchant(merchant.merchantId(), paymentId);
        return CheckoutSessionResponse.from(session, payUrl(session));
    }

    /** The checkout page's address, as the buyer's browser should open it. */
    private String payUrl(CheckoutSession session) {
        UriComponentsBuilder base = publicUrl.isEmpty()
                ? ServletUriComponentsBuilder.fromCurrentContextPath()
                : UriComponentsBuilder.fromUriString(publicUrl);
        return base
                .path("/pay/{token}")
                .buildAndExpand(session.token())
                .toUriString();
    }
}
