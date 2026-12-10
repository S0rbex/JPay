package ukma.jpay.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import ukma.jpay.support.IntegrationTest;
import ukma.jpay.support.TestUsers;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The admin panel is a separate world under {@code /admin}: administrators land there after logging in, and
 * operators can neither open it nor send its forms.
 */
@IntegrationTest
class AdminAccessIT {

    private static final String ANY_ID = UUID.randomUUID().toString();

    @Autowired
    private MockMvc mockMvc;

    @Test
    void adminLandsOnAdminPanel() throws Exception {
        mockMvc.perform(formLogin("/login").user("admin").password(TestUsers.ADMIN_PASSWORD))
                .andExpect(redirectedUrl("/admin"));
        mockMvc.perform(formLogin("/login").user("operator").password(TestUsers.OPERATOR_PASSWORD))
                .andExpect(redirectedUrl("/payments"));
    }

    @Test
    void homeFollowsTheRole() throws Exception {
        mockMvc.perform(get("/").with(user("admin").roles("ADMIN"))).andExpect(redirectedUrl("/admin"));
        mockMvc.perform(get("/").with(user("operator").roles("OPERATOR"))).andExpect(redirectedUrl("/payments"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/admin", "/admin/payments", "/admin/payments/new", "/admin/payments/" + "{id}",
            "/admin/merchants", "/admin/merchants/new", "/admin/providers", "/admin/users", "/admin/audit"})
    void operatorCannotOpenAdminPages(String path) throws Exception {
        mockMvc.perform(get(path.replace("{id}", ANY_ID)).with(user("operator").roles("OPERATOR")))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/admin/payments", "/admin/payments/{id}/refund", "/admin/payments/{id}/resolve",
            "/admin/payments/{id}/delete", "/admin/payments/{id}/reference", "/admin/payments/{id}/attempts",
            "/admin/payments/{id}/attempts/{id}", "/admin/payments/{id}/attempts/{id}/delete",
            "/admin/merchants", "/admin/merchants/{id}", "/admin/merchants/{id}/api-key",
            "/admin/merchants/{id}/delete", "/admin/providers/stripe", "/admin/providers/stripe/delete",
            "/admin/users", "/admin/users/{id}/disable"})
    void operatorCannotSendAdminForms(String path) throws Exception {
        mockMvc.perform(post(path.replace("{id}", ANY_ID)).with(user("operator").roles("OPERATOR")).with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousVisitorIsSentToLogin() throws Exception {
        mockMvc.perform(get("/admin")).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    @Test
    void adminSeesTheShell() throws Exception {
        mockMvc.perform(get("/admin").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("class=\"admin-shell\"")))
                .andExpect(content().string(containsString("aria-label=\"Admin\"")))
                .andExpect(content().string(containsString("Operator view")))
                .andExpect(content().string(containsString("<title>Overview · JPay admin</title>")));
    }

    @Test
    void operatorHeaderHasNoAdminLinks() throws Exception {
        mockMvc.perform(get("/payments").with(user("operator").roles("OPERATOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("href=\"/admin\""))))
                .andExpect(content().string(not(containsString("href=\"/users\""))));
        mockMvc.perform(get("/payments").with(user("admin").roles("ADMIN")))
                .andExpect(content().string(containsString("href=\"/admin\"")))
                .andExpect(content().string(containsString("Admin panel")))
                .andExpect(content().string(not(containsString("href=\"/users\""))));
    }
}
