package ukma.jpay.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import ukma.jpay.payments.provider.TestCards;
import ukma.jpay.payments.service.MerchantApiKeyService;
import ukma.jpay.support.AuthTokens;
import ukma.jpay.support.IntegrationTest;
import ukma.jpay.support.JpayApi;
import ukma.jpay.support.TestUsers;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The hosted checkout end to end: a merchant's server opens a checkout with its secret key, the buyer pays on
 * {@code /pay/{token}}, and the merchant checks the result. Uses the mock providers' test cards.
 */
@IntegrationTest
class CheckoutFlowIT {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private MerchantApiKeyService apiKeys;

    private String admin;
    private UUID merchantId;
    private String merchantKey;

    @BeforeEach
    void setUp() throws Exception {
        admin = AuthTokens.bearer(mockMvc, "admin", TestUsers.ADMIN_PASSWORD);
        merchantId = new JpayApi(mockMvc).createMerchant(admin, "stripe", "liqpay");
        merchantKey = "Bearer " + apiKeys.issue(merchantId);
    }

    @Test
    void onlyAMerchantKeyOpensCheckoutsAndItOpensNothingElse() throws Exception {
        mockMvc.perform(openRequest(null, "10.00", "USD")).andExpect(status().isUnauthorized());
        mockMvc.perform(openRequest("Bearer jpay_sk_notARealKeyAtAll_000000000000", "10.00", "USD"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(openRequest(admin, "10.00", "USD")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/payments").header(HttpHeaders.AUTHORIZATION, merchantKey))
                .andExpect(status().isForbidden());

        UUID oldKeyPayment = open("10.00", "USD").paymentId();
        String oldKey = merchantKey;
        merchantKey = "Bearer " + apiKeys.issue(merchantId);
        mockMvc.perform(get("/api/v1/checkout/sessions/{id}", oldKeyPayment).header(HttpHeaders.AUTHORIZATION, oldKey))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.sql("SELECT count(*) FROM merchant_api_keys WHERE key_hash LIKE 'jpay_sk_%'")
                .query(Long.class).single()).isZero();
    }

    @Test
    void openingACheckoutCreatesAWaitingPaymentAndALink() throws Exception {
        mockMvc.perform(openRequest(merchantKey, "29.00", "USD"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("INITIATED"))
                .andExpect(jsonPath("$.url").value(containsString("/pay/cs_")))
                .andExpect(jsonPath("$.card").doesNotExist());

        mockMvc.perform(openRequest(merchantKey, "29.00", "GBP"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.type").value("urn:jpay:problem:unsupported-currency"));
        mockMvc.perform(post("/api/v1/checkout/sessions").header(HttpHeaders.AUTHORIZATION, merchantKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 5, \"currency\": \"USD\", \"returnUrl\": \"javascript:alert(1)\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void approvedCardPaysAndTheMerchantSeesOnlyTheLastFourDigits() throws Exception {
        Checkout checkout = open("29.00", "USD");

        pay(checkout, TestCards.APPROVED).andExpect(redirectedUrl("/pay/" + checkout.token()));

        mockMvc.perform(get("/api/v1/checkout/sessions/{id}", checkout.paymentId())
                        .header(HttpHeaders.AUTHORIZATION, merchantKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.card").value("Visa •••• 4242"))
                .andExpect(jsonPath("$.customerEmail").value("buyer@example.com"));
        assertThat(attempts(checkout.paymentId())).extracting(row -> row.get("provider_id") + " " + row.get("result"))
                .containsExactly("stripe SUCCEEDED");
        mockMvc.perform(get("/pay/{token}", checkout.token()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Payment complete")));
    }

    @Test
    void declinedCardKeepsTheCheckoutOpenForAnotherCard() throws Exception {
        Checkout checkout = open("12.00", "USD");

        pay(checkout, TestCards.DECLINED);
        mockMvc.perform(get("/pay/{token}", checkout.token()))
                .andExpect(content().string(containsString("Your card was declined.")))
                .andExpect(content().string(containsString("Try another card")))
                .andExpect(content().string(containsString("Pay with card")));

        pay(checkout, "5555555555554444");
        assertThat(paymentStatus(checkout.paymentId())).isEqualTo("SUCCEEDED");
        assertThat(attempts(checkout.paymentId()))
                .extracting(row -> row.get("result") + " " + row.get("card_label") + " " + row.get("detail"))
                .containsExactly("FAILED Visa •••• 0002 Your card was declined.",
                        "SUCCEEDED Mastercard •••• 4444 null");
    }

    @Test
    void whenStripeIsDownJpayFailsOverToTheNextProvider() throws Exception {
        Checkout checkout = open("15.00", "USD");

        pay(checkout, TestCards.STRIPE_UNAVAILABLE);

        assertThat(paymentStatus(checkout.paymentId())).isEqualTo("SUCCEEDED");
        assertThat(jdbc.sql("SELECT provider_id FROM payments WHERE id = ?").param(checkout.paymentId())
                .query(String.class).single()).isEqualTo("liqpay");
        assertThat(attempts(checkout.paymentId()))
                .extracting(row -> row.get("provider_id") + " " + row.get("result"))
                .containsExactly("stripe FAILED", "liqpay SUCCEEDED");
    }

    @Test
    void whenNoProviderAnswersTheBuyerIsNotToldToChangeTheCard() throws Exception {
        // Only Stripe takes euros, so there is nobody to fail over to.
        Checkout checkout = open("15.00", "EUR");

        pay(checkout, TestCards.STRIPE_UNAVAILABLE);

        assertThat(paymentStatus(checkout.paymentId())).isEqualTo("INITIATED");
        mockMvc.perform(get("/pay/{token}", checkout.token()))
                .andExpect(content().string(containsString("reach the payment network")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Try another card"))));
    }

    @Test
    void aPaidCheckoutCannotBePaidTwiceAndBadCardsNeverReachAProvider() throws Exception {
        Checkout checkout = open("9.00", "EUR");
        mockMvc.perform(post("/pay/{token}", checkout.token()).with(csrf())
                        .param("email", "buyer@example.com").param("cardNumber", "4242 4242 4242 4241")
                        .param("expiry", "12 / 20").param("cvc", "12").param("holderName", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("This card number isn’t valid")))
                .andExpect(content().string(containsString("This card has expired.")))
                .andExpect(content().string(containsString("The security code is 3 or 4 digits.")))
                .andExpect(content().string(containsString("Enter the name as it’s printed on the card.")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("4242 4242 4242 4241"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("value=\"12\""))));
        assertThat(attempts(checkout.paymentId())).isEmpty();

        pay(checkout, TestCards.APPROVED);
        pay(checkout, TestCards.APPROVED).andExpect(redirectedUrl("/pay/" + checkout.token()));
        assertThat(attempts(checkout.paymentId())).hasSize(1);
    }

    @Test
    void merchantsSeeOnlyTheirOwnCheckouts() throws Exception {
        Checkout checkout = open("5.00", "USD");
        UUID otherMerchant = new JpayApi(mockMvc).createMerchant(admin, "stripe");
        String otherKey = "Bearer " + apiKeys.issue(otherMerchant);

        mockMvc.perform(get("/api/v1/checkout/sessions/{id}", checkout.paymentId())
                        .header(HttpHeaders.AUTHORIZATION, otherKey))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("urn:jpay:problem:checkout-not-found"));
    }

    @Test
    void theFullCardNumberIsNeverStoredOrAudited() throws Exception {
        Checkout checkout = open("7.00", "USD");
        pay(checkout, TestCards.DECLINED);
        pay(checkout, TestCards.APPROVED);

        for (String table : List.of("audit_log", "checkout_sessions", "payment_attempts")) {
            Long leaks = jdbc.sql("SELECT count(*) FROM " + table + " t WHERE CAST(t AS text) LIKE ? OR CAST(t AS text) LIKE ?")
                    .param("%" + TestCards.APPROVED + "%")
                    .param("%" + TestCards.DECLINED + "%")
                    .query(Long.class).single();
            assertThat(leaks).as(table).isZero();
        }
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'CHECKOUT_PAY'").query(Long.class).single())
                .isGreaterThanOrEqualTo(2);
    }

    @Test
    void staffReadTheLogAndOnlyAdminsRefund() throws Exception {
        Checkout checkout = open("20.00", "USD");
        pay(checkout, TestCards.APPROVED);

        mockMvc.perform(get("/payments").with(user("operator").roles("OPERATOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("buyer@example.com")))
                .andExpect(content().string(containsString("Visa •••• 4242")));
        mockMvc.perform(get("/payments/{id}", checkout.paymentId()).with(user("operator").roles("OPERATOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Test Buyer")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Refund 20.00 USD"))));
        // Administrators see the operator's card exactly as operators do; refunds are in the admin panel.
        mockMvc.perform(get("/payments/{id}", checkout.paymentId()).with(user("admin").roles("ADMIN")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("Refund 20.00 USD"))));
        mockMvc.perform(get("/admin/payments/{id}", checkout.paymentId()).with(user("admin").roles("ADMIN")))
                .andExpect(content().string(containsString("Refund 20.00 USD")))
                .andExpect(content().string(containsString("Test Buyer")));

        mockMvc.perform(post("/admin/payments/{id}/refund", checkout.paymentId())
                        .with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(redirectedUrl("/admin/payments/" + checkout.paymentId()));
        assertThat(paymentStatus(checkout.paymentId())).isEqualTo("REFUNDED");
    }

    @Test
    void unknownLinkShowsAFriendlyPage() throws Exception {
        mockMvc.perform(get("/pay/{token}", "cs_doesNotExist"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("no payment behind this link")));
    }

    // ---------- helpers ----------

    private record Checkout(UUID paymentId, String token) {
    }

    private Checkout open(String amount, String currency) throws Exception {
        String body = mockMvc.perform(openRequest(merchantKey, amount, currency))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.url").value(startsWith("http")))
                .andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(body, "$.url");
        return new Checkout(UUID.fromString(JsonPath.read(body, "$.paymentId")),
                url.substring(url.lastIndexOf('/') + 1));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder openRequest(
            String bearer, String amount, String currency) {
        var request = post("/api/v1/checkout/sessions")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"amount": %s, "currency": "%s", "merchantReference": "it-order",
                         "description": "1 × Test coffee", "returnUrl": "https://shop.example.com/return"}
                        """.formatted(amount, currency));
        return bearer == null ? request : request.header(HttpHeaders.AUTHORIZATION, bearer);
    }

    private ResultActions pay(Checkout checkout, String cardNumber) throws Exception {
        return mockMvc.perform(post("/pay/{token}", checkout.token()).with(csrf())
                .param("email", "buyer@example.com")
                .param("cardNumber", cardNumber)
                .param("expiry", "12 / 34")
                .param("cvc", "123")
                .param("holderName", "Test Buyer"));
    }

    private String paymentStatus(UUID paymentId) {
        return jdbc.sql("SELECT status FROM payments WHERE id = ?").param(paymentId).query(String.class).single();
    }

    private List<Map<String, Object>> attempts(UUID paymentId) {
        return jdbc.sql("SELECT * FROM payment_attempts WHERE payment_id = ? ORDER BY attempt_number")
                .param(paymentId).query().listOfRows();
    }
}
