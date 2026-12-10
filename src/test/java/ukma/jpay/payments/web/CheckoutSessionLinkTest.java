package ukma.jpay.payments.web;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import ukma.jpay.payments.domain.CheckoutSession;
import ukma.jpay.payments.domain.TransactionStatus;
import ukma.jpay.payments.service.CheckoutService;
import ukma.jpay.security.MerchantPrincipal;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The checkout link JPay hands to a merchant is for the buyer's browser. A merchant inside Docker calls JPay at
 * http://app:8080, which no browser can open, so {@code jpay.public-url} says where browsers reach JPay.
 */
class CheckoutSessionLinkTest {

    private final CheckoutService checkouts = mock(CheckoutService.class);
    private final MerchantPrincipal merchant = new MerchantPrincipal(UUID.randomUUID(), "Deep Stack Casino");
    private final CheckoutSession session = new CheckoutSession(UUID.randomUUID(), "cs_test", merchant.merchantId(),
            merchant.merchantName(), new BigDecimal("20.00"), "USD", "chips-1234", "500 chips (Stack)",
            "http://localhost:8082/return", TransactionStatus.INITIATED, null, null, null, null, false,
            Instant.now(), Instant.now().plusSeconds(3600), null);

    @BeforeEach
    void theMerchantCallsJpayInsideDocker() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/checkout/sessions/x");
        request.setServerName("app");
        request.setServerPort(8080);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(checkouts.findForMerchant(merchant.merchantId(), session.paymentId())).thenReturn(session);
    }

    @AfterEach
    void forgetTheRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void theLinkUsesJpaysPublicAddressWhenItIsSet() {
        var controller = new CheckoutSessionController(checkouts, "http://localhost:8080/");

        assertThat(controller.get(merchant, session.paymentId()).url()).isEqualTo("http://localhost:8080/pay/cs_test");
    }

    @Test
    void withoutItTheLinkUsesTheAddressTheMerchantCalled() {
        var controller = new CheckoutSessionController(checkouts, "");

        assertThat(controller.get(merchant, session.paymentId()).url()).isEqualTo("http://app:8080/pay/cs_test");
    }
}
