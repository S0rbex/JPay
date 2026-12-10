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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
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

    // ---------- Corrections ----------

    @Test
    void adminCreatesPaymentByHand() throws Exception {
        mockMvc.perform(get("/admin/payments/new").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Create payment")));

        mockMvc.perform(post("/admin/payments").with(admin()).with(csrf())
                        .param("merchantId", merchantId.toString()).param("amount", "12.50")
                        .param("currency", "USD").param("merchantReference", "by-hand-1"))
                .andExpect(redirectedUrlPattern("/admin/payments/*"))
                .andExpect(flash().attribute("message",
                        "Payment created and sent to Stripe. It stays processing until Stripe answers."));

        assertThat(jdbc.sql("SELECT status FROM payments WHERE merchant_reference = 'by-hand-1'")
                .query(String.class).single()).isEqualTo("PROCESSING");
    }

    @Test
    void newPaymentFormExplainsWhatIsWrong() throws Exception {
        UUID liqpayOnly = api.createMerchant(adminToken, "liqpay");

        mockMvc.perform(post("/admin/payments").with(admin()).with(csrf())
                        .param("merchantId", liqpayOnly.toString()).param("amount", "5.00").param("currency", "EUR"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("adminPaymentForm", "currency"))
                .andExpect(content().string(containsString("None of this merchant&#39;s providers accepts EUR.")));
        mockMvc.perform(post("/admin/payments").with(admin()).with(csrf())
                        .param("merchantId", merchantId.toString()).param("amount", "0").param("currency", "USD"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("adminPaymentForm", "amount"));
        mockMvc.perform(post("/admin/payments").with(admin()).with(csrf())
                        .param("merchantId", UUID.randomUUID().toString()).param("amount", "5.00")
                        .param("currency", "USD"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("adminPaymentForm", "merchantId"));
    }

    @Test
    void amountsAreReadTheWayThePagesWriteThem() throws Exception {
        // "1 250.00" is how JPay itself shows amounts; "12,50" is how many people type them.
        mockMvc.perform(post("/admin/payments").with(admin()).with(csrf())
                        .param("merchantId", merchantId.toString()).param("amount", "1 250.00")
                        .param("currency", "USD").param("merchantReference", "spaced-amount"))
                .andExpect(redirectedUrlPattern("/admin/payments/*"));
        mockMvc.perform(post("/admin/payments").with(admin()).with(csrf())
                        .param("merchantId", merchantId.toString()).param("amount", "12,50")
                        .param("currency", "USD").param("merchantReference", "comma-amount"))
                .andExpect(redirectedUrlPattern("/admin/payments/*"));
        assertThat(jdbc.sql("SELECT amount FROM payments WHERE merchant_reference = 'spaced-amount'")
                .query(java.math.BigDecimal.class).single()).isEqualByComparingTo("1250.00");
        assertThat(jdbc.sql("SELECT amount FROM payments WHERE merchant_reference = 'comma-amount'")
                .query(java.math.BigDecimal.class).single()).isEqualByComparingTo("12.50");

        mockMvc.perform(post("/admin/payments").with(admin()).with(csrf())
                        .param("merchantId", merchantId.toString()).param("amount", "twelve")
                        .param("currency", "USD"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Enter an amount like 12.50.")))
                .andExpect(content().string(not(containsString("Failed to convert"))));
    }

    @Test
    void adminChangesOrderNumberWhileOpen() throws Exception {
        UUID paymentId = api.createPayment(adminToken, merchantId, "3.00", "USD", "old-ref");

        mockMvc.perform(get("/admin/payments/{id}", paymentId).with(admin()))
                .andExpect(content().string(containsString("/admin/payments/" + paymentId + "/reference")));
        mockMvc.perform(post("/admin/payments/{id}/reference", paymentId).with(admin()).with(csrf())
                        .param("merchantReference", "new-ref"))
                .andExpect(redirectedUrl("/admin/payments/" + paymentId))
                .andExpect(flash().attribute("message", "Order number saved."));
        assertThat(jdbc.sql("SELECT merchant_reference FROM payments WHERE id = ?").param(paymentId)
                .query(String.class).single()).isEqualTo("new-ref");
    }

    @Test
    void attemptsCanBeAddedChangedAndDeletedWhileOpen() throws Exception {
        UUID paymentId = api.createPayment(adminToken, merchantId, "4.00", "USD", "attempts");

        mockMvc.perform(get("/admin/payments/{id}", paymentId).with(admin()))
                .andExpect(content().string(containsString("Add attempt")))
                .andExpect(content().string(containsString("Changing an attempt doesn't change the payment's status.")));
        mockMvc.perform(post("/admin/payments/{id}/attempts", paymentId).with(admin()).with(csrf())
                        .param("providerId", "stripe").param("result", "FAILED"))
                .andExpect(redirectedUrl("/admin/payments/" + paymentId))
                .andExpect(flash().attribute("message", "Attempt #2 added."));
        UUID second = attemptId(paymentId, 2);

        mockMvc.perform(post("/admin/payments/{id}/attempts/{a}", paymentId, second).with(admin()).with(csrf())
                        .param("result", "SUCCEEDED"))
                .andExpect(flash().attribute("message", "Attempt #2 is now succeeded."));
        assertThat(jdbc.sql("SELECT result FROM payment_attempts WHERE id = ?").param(second)
                .query(String.class).single()).isEqualTo("SUCCEEDED");
        assertThat(statusOf(paymentId)).isEqualTo("PROCESSING");

        mockMvc.perform(post("/admin/payments/{id}/attempts/{a}/delete", paymentId, second).with(admin()).with(csrf()))
                .andExpect(flash().attribute("message", "Attempt #2 deleted."));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM payment_attempts WHERE payment_id = ?").param(paymentId)
                .query(Long.class).single()).isOne();

        mockMvc.perform(post("/admin/payments/{id}/attempts", paymentId).with(admin()).with(csrf())
                        .param("providerId", "nope").param("result", "FAILED"))
                .andExpect(flash().attribute("error", "There's no provider with that id. Nothing was changed."));
        mockMvc.perform(post("/admin/payments/{id}/attempts", paymentId).with(admin()).with(csrf())
                        .param("providerId", "stripe").param("result", "MAYBE"))
                .andExpect(flash().attribute("error", "Choose a result: submitted, succeeded or failed. Nothing was changed."));
    }

    @Test
    void anEndedPaymentRefusesEveryCorrection() throws Exception {
        UUID paymentId = succeededPayment("ended");
        UUID first = attemptId(paymentId, 1);
        String ended = "This payment has ended, so its history can't be changed. Nothing was changed.";

        mockMvc.perform(get("/admin/payments/{id}", paymentId).with(admin()))
                .andExpect(content().string(not(containsString("/reference"))))
                .andExpect(content().string(not(containsString("Add attempt"))))
                .andExpect(content().string(containsString("This payment has ended")));

        mockMvc.perform(post("/admin/payments/{id}/reference", paymentId).with(admin()).with(csrf())
                        .param("merchantReference", "changed"))
                .andExpect(flash().attribute("error", ended));
        mockMvc.perform(post("/admin/payments/{id}/attempts", paymentId).with(admin()).with(csrf())
                        .param("providerId", "stripe").param("result", "FAILED"))
                .andExpect(flash().attribute("error", ended));
        mockMvc.perform(post("/admin/payments/{id}/attempts/{a}", paymentId, first).with(admin()).with(csrf())
                        .param("result", "FAILED"))
                .andExpect(flash().attribute("error", ended));
        mockMvc.perform(post("/admin/payments/{id}/attempts/{a}/delete", paymentId, first).with(admin()).with(csrf()))
                .andExpect(flash().attribute("error", ended));

        assertThat(jdbc.sql("SELECT merchant_reference FROM payments WHERE id = ?").param(paymentId)
                .query(String.class).single()).isEqualTo("ended");
        assertThat(jdbc.sql("SELECT result FROM payment_attempts WHERE payment_id = ?").param(paymentId)
                .query(String.class).list()).containsExactly("SUCCEEDED");
    }

    @Test
    void onlyFailedPaymentsCanBeDeleted() throws Exception {
        UUID open = api.createPayment(adminToken, merchantId, "9.00", "USD", "still-open");
        mockMvc.perform(post("/admin/payments/{id}/delete", open).with(admin()).with(csrf()))
                .andExpect(redirectedUrl("/admin/payments/" + open))
                .andExpect(flash().attribute("error", "Only a failed payment can be deleted. Nothing was changed."));
        assertThat(statusOf(open)).isEqualTo("PROCESSING");

        UUID failed = api.createPayment(adminToken, merchantId, "9.00", "USD", "to-delete");
        api.webhook(adminToken, "stripe", failed, "PAYMENT_FAILED").andExpect(status().isAccepted());
        mockMvc.perform(get("/admin/payments/{id}", failed).with(admin()))
                .andExpect(content().string(containsString("/admin/payments/" + failed + "/delete")));
        mockMvc.perform(post("/admin/payments/{id}/delete", failed).with(admin()).with(csrf()))
                .andExpect(redirectedUrl("/admin/payments"))
                .andExpect(flash().attribute("message", "Deleted the failed payment of 9.00 USD."));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM payments WHERE id = ?").param(failed).query(Long.class).single())
                .isZero();
    }

    private UUID attemptId(UUID paymentId, int number) {
        return jdbc.sql("SELECT id FROM payment_attempts WHERE payment_id = ? AND attempt_number = ?")
                .params(paymentId, number).query(UUID.class).single();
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
