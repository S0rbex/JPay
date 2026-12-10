package ukma.jpay.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import ukma.jpay.support.AuthTokens;
import ukma.jpay.support.IntegrationTest;
import ukma.jpay.support.JpayApi;
import ukma.jpay.support.TestUsers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Payments in the admin panel: the same log and card as the operator's, with the administrator's actions on them
 * (refunds, and corrections while a payment is still open).
 */
@IntegrationTest
class AdminPaymentPagesIT {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbc;
    private JpayApi api;
    private String adminToken;
    private UUID merchantId;

    @BeforeEach
    void setUp() throws Exception {
        api = new JpayApi(mockMvc);
        adminToken = AuthTokens.bearer(mockMvc, "admin", TestUsers.ADMIN_PASSWORD);
        merchantId = api.createMerchant(adminToken, "stripe");
    }

    // ---------- Log and card ----------

    @Test
    void adminLogLinksToAdminCards() throws Exception {
        UUID paymentId = api.createPayment(adminToken, merchantId, "7.00", "USD", "admin-log");

        mockMvc.perform(get("/admin/payments").param("merchant", merchantId.toString()).with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("href=\"/admin/payments/" + paymentId + "\"")))
                .andExpect(content().string(containsString("href=\"/admin/payments?status=attention")))
                .andExpect(content().string(containsString("New payment")))
                .andExpect(content().string(not(containsString("href=\"/payments/" + paymentId + "\""))));
        mockMvc.perform(get("/admin/payments/{id}", paymentId).with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("admin-log")))
                .andExpect(content().string(containsString("href=\"/admin/payments\"")));
    }

    @Test
    void unknownPaymentIsNotFound() throws Exception {
        mockMvc.perform(get("/admin/payments/{id}", UUID.randomUUID()).with(admin()))
                .andExpect(status().isNotFound());
    }

    @Test
    void adminRefundsFromTheAdminCard() throws Exception {
        UUID paymentId = succeededPayment("admin-refund");

        mockMvc.perform(get("/admin/payments/{id}", paymentId).with(admin()))
                .andExpect(content().string(containsString("Refund 9.00 USD")));
        mockMvc.perform(post("/admin/payments/{id}/refund", paymentId).with(admin()).with(csrf()))
                .andExpect(redirectedUrl("/admin/payments/" + paymentId))
                .andExpect(flash().attribute("message", "Refunded. 9.00 USD goes back to the buyer's card."));
        assertThat(statusOf(paymentId)).isEqualTo("REFUNDED");

        mockMvc.perform(post("/admin/payments/{id}/refund", paymentId).with(admin()).with(csrf()))
                .andExpect(flash().attribute("error",
                        "Only a succeeded payment can be refunded. Its current status is shown below."));
    }

    @Test
    void operatorPagesHaveNoRefund() throws Exception {
        UUID paymentId = succeededPayment("no-refund");

        mockMvc.perform(get("/payments/{id}", paymentId).with(user("operator").roles("OPERATOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("/refund"))));
        mockMvc.perform(get("/payments/{id}", paymentId).with(admin()))
                .andExpect(content().string(not(containsString("/refund"))));
        mockMvc.perform(post("/payments/{id}/refund", paymentId).with(admin()).with(csrf()))
                .andExpect(status().is4xxClientError());
        assertThat(statusOf(paymentId)).isEqualTo("SUCCEEDED");
    }

    @Test
    void adminResolvesAStuckPaymentFromTheAdminCard() throws Exception {
        UUID paymentId = api.createPayment(adminToken, merchantId, "12.00", "USD", "admin-resolve");
        jdbc.sql("UPDATE payments SET created_at = created_at - interval '2 hours' WHERE id = ?")
                .param(paymentId).update();

        mockMvc.perform(get("/admin/payments/{id}", paymentId).with(admin()))
                .andExpect(content().string(containsString("/admin/payments/" + paymentId + "/resolve")));
        mockMvc.perform(post("/admin/payments/{id}/resolve", paymentId).with(admin()).with(csrf())
                        .param("outcome", "FAILED").param("note", "Stripe support: declined"))
                .andExpect(redirectedUrl("/admin/payments/" + paymentId))
                .andExpect(flash().attribute("message", containsString("Marked as failed")));
        assertThat(statusOf(paymentId)).isEqualTo("FAILED");
    }

    private UUID succeededPayment(String reference) throws Exception {
        UUID paymentId = api.createPayment(adminToken, merchantId, "9.00", "USD", reference);
        api.webhook(adminToken, "stripe", paymentId, "PAYMENT_SUCCEEDED").andExpect(status().isAccepted());
        return paymentId;
    }

    private String statusOf(UUID paymentId) {
        return jdbc.sql("SELECT status FROM payments WHERE id = ?").param(paymentId).query(String.class).single();
    }

    private static RequestPostProcessor admin() {
        return user("admin").roles("ADMIN");
    }
}
