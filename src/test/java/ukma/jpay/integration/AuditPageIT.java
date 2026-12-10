package ukma.jpay.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import ukma.jpay.support.AuthTokens;
import ukma.jpay.support.IntegrationTest;
import ukma.jpay.support.JpayApi;
import ukma.jpay.support.TestUsers;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The audit log in the admin panel: who changed what and when, filtered by action, person and outcome. */
@IntegrationTest
class AuditPageIT {

    @Autowired
    private MockMvc mockMvc;
    private JpayApi api;
    private String adminToken;
    private String operatorToken;

    @BeforeEach
    void setUp() throws Exception {
        api = new JpayApi(mockMvc);
        adminToken = AuthTokens.bearer(mockMvc, "admin", TestUsers.ADMIN_PASSWORD);
        operatorToken = AuthTokens.bearer(mockMvc, "operator", TestUsers.OPERATOR_PASSWORD);
    }

    @Test
    void showsWhoChangedWhat() throws Exception {
        String email = createMerchant();

        mockMvc.perform(get("/admin/audit").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Created a merchant")))
                .andExpect(content().string(containsString(email)))
                .andExpect(content().string(containsString("Records older than 30 days are deleted every night")));
    }

    @Test
    void filtersByAction() throws Exception {
        String email = createMerchant();
        UUID merchantId = api.createMerchant(adminToken, "stripe");
        String reference = "audit-" + UUID.randomUUID();
        api.createPayment(adminToken, merchantId, "1.00", "USD", reference);

        mockMvc.perform(get("/admin/audit").param("action", "MERCHANT_CREATE").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(email)))
                .andExpect(content().string(not(containsString(reference))));
        mockMvc.perform(get("/admin/audit").param("action", "PAYMENT_CREATE").with(admin()))
                .andExpect(content().string(containsString(reference)))
                .andExpect(content().string(not(containsString(email))));
    }

    @Test
    void filtersByPersonAndShowsFailures() throws Exception {
        String adminsEmail = createMerchant();
        UUID merchantId = api.createMerchant(adminToken, "stripe");
        UUID paymentId = api.createPayment(adminToken, merchantId, "1.00", "USD", "audit-person");
        String note = "ticket-" + UUID.randomUUID();
        resolve(paymentId, note).andExpect(status().isOk());
        // Resolving it again fails: it isn't processing any more. The failure is audited too.
        String secondNote = "again-" + UUID.randomUUID();
        resolve(paymentId, secondNote).andExpect(status().isConflict());

        mockMvc.perform(get("/admin/audit").param("user", "operator").with(admin()))
                .andExpect(content().string(containsString(note)))
                .andExpect(content().string(not(containsString(adminsEmail))));
        mockMvc.perform(get("/admin/audit").param("user", "operator").param("outcome", "failed").with(admin()))
                .andExpect(content().string(containsString(secondNote)))
                .andExpect(content().string(containsString("FAILED")))
                .andExpect(content().string(not(containsString(note))));
    }

    @Test
    void filtersThatMatchNothingSaySo() throws Exception {
        mockMvc.perform(get("/admin/audit").param("action", "NOPE").param("user", "ghost").param("page", "-3")
                        .with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("No records match these filters.")));
        mockMvc.perform(get("/admin/audit").param("page", "999999999").with(admin()))
                .andExpect(status().isOk());
    }

    @Test
    void aPagePastTheEndShowsTheLastPage() throws Exception {
        String email = createMerchant();

        // For example a bookmarked "Older" page after the nightly cleanup removed old records.
        mockMvc.perform(get("/admin/audit").param("action", "MERCHANT_CREATE").param("page", "100000").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("No records yet"))))
                .andExpect(content().string(not(containsString("No records match these filters."))))
                .andExpect(content().string(containsString("Created a merchant")));
        mockMvc.perform(get("/admin/audit").param("action", "MERCHANT_CREATE").with(admin()))
                .andExpect(content().string(containsString(email)));
    }

    private String createMerchant() throws Exception {
        String email = "audit-" + UUID.randomUUID() + "@example.com";
        mockMvc.perform(post("/api/v1/merchants").header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Audit Shop", "contactEmail": "%s",
                                 "defaultCurrency": "USD", "providerIds": ["stripe"]}""".formatted(email)))
                .andExpect(status().isCreated());
        return email;
    }

    private org.springframework.test.web.servlet.ResultActions resolve(UUID paymentId, String note)
            throws Exception {
        return mockMvc.perform(post("/api/v1/payments/{id}/resolution", paymentId)
                .header(HttpHeaders.AUTHORIZATION, operatorToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"outcome\": \"SUCCEEDED\", \"note\": \"%s\"}".formatted(note)));
    }

    private static RequestPostProcessor admin() {
        return user("admin").roles("ADMIN");
    }
}
