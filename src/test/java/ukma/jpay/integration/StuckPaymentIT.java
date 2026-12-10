package ukma.jpay.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import ukma.jpay.payments.service.PaymentService;
import ukma.jpay.support.AuthTokens;
import ukma.jpay.support.IntegrationTest;
import ukma.jpay.support.JpayApi;
import ukma.jpay.support.TestUsers;

import java.time.Duration;
import java.util.Map;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A payment stuck in Processing because the provider's notification never came: staff find it under "Needs
 * attention", check the provider's dashboard and record its answer, in the API or on the payment page.
 */
@IntegrationTest
class StuckPaymentIT {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private PaymentService paymentService;
    private JpayApi api;
    private String admin;
    private String operator;
    private UUID merchantId;

    @BeforeEach
    void setUp() throws Exception {
        api = new JpayApi(mockMvc);
        admin = AuthTokens.bearer(mockMvc, "admin", TestUsers.ADMIN_PASSWORD);
        operator = AuthTokens.bearer(mockMvc, "operator", TestUsers.OPERATOR_PASSWORD);
        merchantId = api.createMerchant(admin, "stripe");
    }

    @Test
    void operatorResolvesThroughTheApiLikeTheProviderWould() throws Exception {
        UUID paymentId = api.createPayment(admin, merchantId, "12.00", "USD", "stuck-api");

        resolve(paymentId, "{\"outcome\": \"SUCCEEDED\", \"note\": \"Stripe ticket 4411\"}", operator)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        assertThat(statusOf(paymentId)).isEqualTo("SUCCEEDED");
        assertThat(latestAttempt(paymentId))
                .containsEntry("result", "SUCCEEDED")
                .containsEntry("detail", "Resolved by operator: Stripe ticket 4411");
        Map<String, Object> audit = jdbc.sql("""
                        SELECT username, arguments, exception_thrown FROM audit_log
                        WHERE action = 'PAYMENT_RESOLVE' AND arguments LIKE ? ORDER BY occurred_at DESC LIMIT 1""")
                .param("%" + paymentId + "%").query().singleRow();
        assertThat(audit).containsEntry("username", "operator").containsEntry("exception_thrown", false);
        assertThat((String) audit.get("arguments")).contains("Stripe ticket 4411");

        // Settled is settled: nobody resolves it a second time.
        resolve(paymentId, "{\"outcome\": \"FAILED\", \"note\": \"changed my mind\"}", admin)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:jpay:problem:payment-not-processing"))
                .andExpect(jsonPath("$.currentStatus").value("SUCCEEDED"));
        assertThat(statusOf(paymentId)).isEqualTo("SUCCEEDED");
    }

    @Test
    void aResolutionNeedsOneOfTheTwoAnswersAndANote() throws Exception {
        UUID paymentId = api.createPayment(admin, merchantId, "12.00", "USD", "stuck-invalid");

        resolve(paymentId, "{\"outcome\": \"FAILED\"}", operator).andExpect(status().isBadRequest());
        resolve(paymentId, "{\"outcome\": \"FAILED\", \"note\": \"  \"}", operator).andExpect(status().isBadRequest());
        resolve(paymentId, "{\"outcome\": \"REFUNDED\", \"note\": \"ticket\"}", operator)
                .andExpect(status().isBadRequest());
        resolve(paymentId, "{\"note\": \"ticket\"}", operator).andExpect(status().isBadRequest());

        assertThat(statusOf(paymentId)).isEqualTo("PROCESSING");
        assertThat(latestAttempt(paymentId)).containsEntry("result", "SUBMITTED");
    }

    @Test
    void operatorResolvesFromThePaymentPage() throws Exception {
        UUID paymentId = api.createPayment(admin, merchantId, "12.00", "USD", "stuck-page");
        waitedTwoHours(paymentId);

        mockMvc.perform(get("/payments/{id}", paymentId).with(user("operator").roles("OPERATOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Resolve by hand")))
                .andExpect(content().string(containsString("has had the payment for")))
                .andExpect(content().string(containsString("confirmed it's paid")));

        // Without a note nothing changes.
        mockMvc.perform(post("/payments/{id}/resolve", paymentId).with(user("operator").roles("OPERATOR"))
                        .with(csrf()).param("outcome", "FAILED").param("note", " "))
                .andExpect(redirectedUrl("/payments/" + paymentId))
                .andExpect(flash().attribute("error", containsString("Nothing was changed")));
        assertThat(statusOf(paymentId)).isEqualTo("PROCESSING");

        mockMvc.perform(post("/payments/{id}/resolve", paymentId).with(user("operator").roles("OPERATOR"))
                        .with(csrf()).param("outcome", "FAILED").param("note", "Stripe: card issuer declined"))
                .andExpect(redirectedUrl("/payments/" + paymentId))
                .andExpect(flash().attribute("message", containsString("Marked as failed")));
        assertThat(statusOf(paymentId)).isEqualTo("FAILED");
        assertThat(latestAttempt(paymentId))
                .containsEntry("result", "FAILED")
                .containsEntry("detail", "Resolved by operator: Stripe: card issuer declined");

        mockMvc.perform(get("/payments/{id}", paymentId).with(user("operator").roles("OPERATOR")))
                .andExpect(content().string(not(containsString("Resolve by hand"))))
                .andExpect(content().string(containsString("Resolved by operator: Stripe: card issuer declined")));

        mockMvc.perform(post("/payments/{id}/resolve", paymentId).with(user("operator").roles("OPERATOR"))
                        .with(csrf()).param("outcome", "SUCCEEDED").param("note", "second try"))
                .andExpect(flash().attribute("error", containsString("it's failed now")));
        assertThat(statusOf(paymentId)).isEqualTo("FAILED");

        // A form posted from another site carries no CSRF token.
        mockMvc.perform(post("/payments/{id}/resolve", paymentId).with(user("operator").roles("OPERATOR"))
                        .param("outcome", "SUCCEEDED").param("note", "forged"))
                .andExpect(status().isForbidden());
    }

    @Test
    void administratorsResolveToo() throws Exception {
        UUID paymentId = api.createPayment(admin, merchantId, "12.00", "USD", "stuck-admin");

        mockMvc.perform(post("/payments/{id}/resolve", paymentId).with(user("admin").roles("ADMIN"))
                        .with(csrf()).param("outcome", "SUCCEEDED").param("note", "Stripe dashboard shows paid"))
                .andExpect(flash().attribute("message", containsString("Marked as paid")));
        assertThat(statusOf(paymentId)).isEqualTo("SUCCEEDED");
    }

    @Test
    void needsAttentionListsOnlyPaymentsThatWaitedTooLong() throws Exception {
        UUID stuck = api.createPayment(admin, merchantId, "12.00", "USD", "attention-old");
        api.createPayment(admin, merchantId, "12.00", "USD", "attention-new");
        waitedTwoHours(stuck);

        mockMvc.perform(get("/payments").param("status", "attention").param("merchant", merchantId.toString())
                        .with(user("operator").roles("OPERATOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("attention-old")))
                .andExpect(content().string(containsString("Waiting 2 h")))
                .andExpect(content().string(not(containsString("attention-new"))));
        mockMvc.perform(get("/payments").param("merchant", merchantId.toString())
                        .with(user("operator").roles("OPERATOR")))
                .andExpect(content().string(containsString("1 has waited over 30 min and needs attention.")))
                .andExpect(content().string(containsString("attention-new")));
    }

    @Test
    void countStuckCountsOnlyPaymentsThatWaitedTooLong() throws Exception {
        long before = paymentService.countStuck(Duration.ofMinutes(30));
        UUID stuck = api.createPayment(admin, merchantId, "12.00", "USD", "count-old");
        api.createPayment(admin, merchantId, "12.00", "USD", "count-new");
        UUID settled = api.createPayment(admin, merchantId, "12.00", "USD", "count-settled");
        waitedTwoHours(stuck);
        waitedTwoHours(settled);
        resolve(settled, "{\"outcome\": \"FAILED\", \"note\": \"Stripe ticket 9\"}", operator)
                .andExpect(status().isOk());

        assertThat(paymentService.countStuck(Duration.ofMinutes(30))).isEqualTo(before + 1);
    }

    private ResultActions resolve(UUID paymentId, String body, String bearer) throws Exception {
        return mockMvc.perform(post("/api/v1/payments/{id}/resolution", paymentId)
                .header(HttpHeaders.AUTHORIZATION, bearer)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private void waitedTwoHours(UUID paymentId) {
        jdbc.sql("UPDATE payments SET created_at = created_at - interval '2 hours' WHERE id = ?")
                .param(paymentId).update();
    }

    private String statusOf(UUID paymentId) {
        return jdbc.sql("SELECT status FROM payments WHERE id = ?").param(paymentId).query(String.class).single();
    }

    private Map<String, Object> latestAttempt(UUID paymentId) {
        return jdbc.sql("SELECT result, detail FROM payment_attempts WHERE payment_id = ? "
                        + "ORDER BY attempt_number DESC LIMIT 1")
                .param(paymentId).query().singleRow();
    }
}
