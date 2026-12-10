package ukma.jpay.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import ukma.jpay.support.AuthTokens;
import ukma.jpay.support.IntegrationTest;
import ukma.jpay.support.JpayApi;
import ukma.jpay.support.TestUsers;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The role matrix: OPERATOR reads everything and resolves stuck payments; ADMIN also manages reference data, users,
 * and creates or corrects payments and attempts by hand.
 */
@IntegrationTest
class RoleAccessIT {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbc;
    private JpayApi api;
    private String admin;
    private String operator;
    private UUID merchantId;
    private UUID paymentId;
    private UUID attemptId;

    @BeforeEach
    void setUp() throws Exception {
        api = new JpayApi(mockMvc);
        admin = AuthTokens.bearer(mockMvc, "admin", TestUsers.ADMIN_PASSWORD);
        operator = AuthTokens.bearer(mockMvc, "operator", TestUsers.OPERATOR_PASSWORD);
        merchantId = api.createMerchant(admin, "stripe");
        paymentId = api.createPayment(admin, merchantId, "10.00", "USD", "roles");
        attemptId = jdbc.sql("SELECT id FROM payment_attempts WHERE payment_id = ?")
                .param(paymentId).query(UUID.class).single();
    }

    @Test
    void staffCanReadEverything() throws Exception {
        for (String staff : List.of(operator, admin)) {
            perform(get("/api/v1/merchants"), staff).andExpect(status().isOk());
            perform(get("/api/v1/providers"), staff).andExpect(status().isOk());
            perform(get("/api/v1/payments"), staff).andExpect(status().isOk());
            perform(get("/api/v1/payments/{id}/attempts", paymentId), staff).andExpect(status().isOk());
        }
    }

    @Test
    void operatorCannotWritePaymentsAttemptsReferenceDataOrWebhooks() throws Exception {
        api.postPayment(operator, merchantId, "1.00", "USD", "by-operator").andExpect(status().isForbidden());
        perform(json(post("/api/v1/payments/{id}/attempts", paymentId),
                "{\"providerId\": \"stripe\", \"result\": \"SUCCEEDED\"}"), operator)
                .andExpect(status().isForbidden());
        perform(json(patch("/api/v1/payments/{id}", paymentId), "{\"merchantReference\": \"renamed\"}"), operator)
                .andExpect(status().isForbidden());
        perform(json(patch("/api/v1/payments/{id}/attempts/{a}", paymentId, attemptId), "{\"result\": \"FAILED\"}"),
                operator).andExpect(status().isForbidden());

        perform(json(put("/api/v1/merchants/{id}", merchantId), """
                {"name": "Hijacked", "contactEmail": "h@example.com", "defaultCurrency": "USD", "providerIds": []}
                """), operator).andExpect(status().isForbidden());
        perform(delete("/api/v1/merchants/{id}", merchantId), operator).andExpect(status().isForbidden());
        perform(json(post("/api/v1/providers"), "{\"id\": \"evil\", \"name\": \"Evil\", \"priority\": 1}"), operator)
                .andExpect(status().isForbidden());
        perform(json(put("/api/v1/providers/stripe"), "{\"name\": \"Stripe\", \"priority\": 9}"), operator)
                .andExpect(status().isForbidden());
        perform(delete("/api/v1/payments/{id}/attempts/{a}", paymentId, attemptId), operator)
                .andExpect(status().isForbidden());
        perform(delete("/api/v1/payments/{id}", paymentId), operator).andExpect(status().isForbidden());
        api.webhook(operator, "stripe", paymentId, "PAYMENT_SUCCEEDED").andExpect(status().isForbidden());

        assertThat(jdbc.sql("SELECT status FROM payments WHERE id = ?").param(paymentId).query(String.class).single())
                .isEqualTo("PROCESSING");
        assertThat(jdbc.sql("SELECT merchant_reference FROM payments WHERE id = ?").param(paymentId)
                .query(String.class).single()).isEqualTo("roles");
        assertThat(jdbc.sql("SELECT result FROM payment_attempts WHERE payment_id = ?").param(paymentId)
                .query(String.class).list()).containsExactly("SUBMITTED");
        assertThat(jdbc.sql("SELECT count(*) FROM payments WHERE merchant_reference = 'by-operator'")
                .query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT name FROM merchants WHERE id = ?").param(merchantId).query(String.class).single())
                .isEqualTo("IT Shop");
    }

    @Test
    void operatorResolvesAStuckPayment() throws Exception {
        perform(json(post("/api/v1/payments/{id}/resolution", paymentId),
                "{\"outcome\": \"SUCCEEDED\", \"note\": \"Stripe ticket 4411\"}"), operator)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
    }

    @Test
    void nobodyRewritesTheHistoryOfAPaymentThatHasEnded() throws Exception {
        api.webhook(admin, "stripe", paymentId, "PAYMENT_SUCCEEDED").andExpect(status().isAccepted());

        perform(json(patch("/api/v1/payments/{id}/attempts/{a}", paymentId, attemptId), "{\"result\": \"FAILED\"}"),
                admin)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:jpay:problem:payment-settled"))
                .andExpect(jsonPath("$.currentStatus").value("SUCCEEDED"));
        perform(json(post("/api/v1/payments/{id}/attempts", paymentId),
                "{\"providerId\": \"stripe\", \"result\": \"SUCCEEDED\"}"), admin)
                .andExpect(status().isConflict());
        perform(json(patch("/api/v1/payments/{id}", paymentId), "{\"merchantReference\": \"other\"}"), admin)
                .andExpect(status().isConflict());
        perform(delete("/api/v1/payments/{id}/attempts/{a}", paymentId, attemptId), admin)
                .andExpect(status().isConflict());

        assertThat(jdbc.sql("SELECT result FROM payment_attempts WHERE payment_id = ?").param(paymentId)
                .query(String.class).list()).containsExactly("SUCCEEDED");
        assertThat(jdbc.sql("SELECT merchant_reference FROM payments WHERE id = ?").param(paymentId)
                .query(String.class).single()).isEqualTo("roles");
    }

    @Test
    void adminCanDoWhatOperatorsCannot() throws Exception {
        perform(delete("/api/v1/payments/{id}/attempts/{a}", paymentId, attemptId), admin)
                .andExpect(status().isNoContent());
        api.webhook(admin, "stripe", paymentId, "PAYMENT_SUCCEEDED").andExpect(status().isAccepted());
        api.postPayment(admin, merchantId, "2.00", "USD", "admin-is-also-operator").andExpect(status().isCreated());
    }

    @Test
    void webPagesFollowTheSameRoles() throws Exception {
        mockMvc.perform(get("/merchants").with(user("operator").roles("OPERATOR"))).andExpect(status().isOk());
        mockMvc.perform(get("/admin/merchants/new").with(user("operator").roles("OPERATOR")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/merchants/new").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
        mockMvc.perform(get("/payments").with(user("operator").roles("OPERATOR"))).andExpect(status().isOk());
        mockMvc.perform(get("/payments/{id}", paymentId).with(user("operator").roles("OPERATOR")))
                .andExpect(status().isOk());
        // Payments come from buyers on the checkout page: nobody creates them in the web UI, only admins refund.
        mockMvc.perform(get("/payments/new").with(user("admin").roles("ADMIN"))).andExpect(status().is4xxClientError());
        mockMvc.perform(post("/admin/payments/{id}/refund", paymentId).with(user("operator").roles("OPERATOR"))
                        .with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/payments/{id}/refund", paymentId).with(user("admin").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(post("/admin/merchants/{id}/api-key", merchantId).with(user("operator").roles("OPERATOR"))
                        .with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/pay/{token}", "cs_unknown")).andExpect(status().isNotFound());
        mockMvc.perform(get("/admin/users").with(user("operator").roles("OPERATOR")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/users").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
        // User management lives in the admin panel only.
        mockMvc.perform(get("/users").with(user("admin").roles("ADMIN"))).andExpect(status().isNotFound());
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String bearer) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
