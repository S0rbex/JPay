package ukma.jpay.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import ukma.jpay.support.AuthTokens;
import ukma.jpay.support.IntegrationTest;
import ukma.jpay.support.JpayApi;
import ukma.jpay.support.TestUsers;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The admin panel's first page: routes, what needs an administrator, the background jobs and the latest changes. */
@IntegrationTest
class AdminOverviewIT {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbc;
    private JpayApi api;
    private String adminToken;

    @BeforeEach
    void setUp() throws Exception {
        api = new JpayApi(mockMvc);
        adminToken = AuthTokens.bearer(mockMvc, "admin", TestUsers.ADMIN_PASSWORD);
    }

    @Test
    void showsStuckPaymentsRoutesAndJobs() throws Exception {
        UUID merchantId = api.createMerchant(adminToken, "stripe");
        UUID paymentId = api.createPayment(adminToken, merchantId, "12.00", "USD", "overview-stuck");
        // The overview lists only the longest-waiting stuck payments, and other tests leave theirs 2 hours old
        // in the shared database; 30 days puts this one first whatever order the test classes run in.
        jdbc.sql("UPDATE payments SET created_at = created_at - interval '30 days' WHERE id = ?")
                .param(paymentId).update();

        mockMvc.perform(get("/admin").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Needs you")))
                .andExpect(content().string(containsString("href=\"/admin/payments/" + paymentId + "\"")))
                .andExpect(content().string(containsString("href=\"/admin/payments?status=attention\"")))
                .andExpect(content().string(containsString("class=\"route-map\"")))
                .andExpect(content().string(containsString("1st choice")))
                .andExpect(content().string(containsString("Provider health")))
                .andExpect(content().string(containsString("Audit cleanup")))
                .andExpect(content().string(containsString("class=\"rail-count\"")));
    }

    @Test
    void showsTheLatestChanges() throws Exception {
        String email = "overview-" + UUID.randomUUID() + "@example.com";
        mockMvc.perform(post("/api/v1/merchants").header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Overview Shop", "contactEmail": "%s",
                                 "defaultCurrency": "USD", "providerIds": ["stripe"]}""".formatted(email)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/admin").with(admin()))
                .andExpect(content().string(containsString("Latest changes")))
                .andExpect(content().string(containsString("Created a merchant")))
                .andExpect(content().string(containsString("href=\"/admin/audit\"")));
    }

    @Test
    void rendersBeforeAnyJobHasRun() throws Exception {
        jdbc.sql("DELETE FROM provider_health_snapshot").update();
        jdbc.sql("DELETE FROM payment_daily_summary").update();
        jdbc.sql("DELETE FROM shedlock").update();

        mockMvc.perform(get("/admin").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Not checked yet")))
                .andExpect(content().string(containsString("Not run yet")));
    }

    private static RequestPostProcessor admin() {
        return user("admin").roles("ADMIN");
    }
}
