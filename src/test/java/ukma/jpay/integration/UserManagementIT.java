package ukma.jpay.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import ukma.jpay.security.Role;
import ukma.jpay.security.UserAccountService;
import ukma.jpay.security.UserAccountService.IssuedPassword;
import ukma.jpay.security.UserRepository;
import ukma.jpay.support.IntegrationTest;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class UserManagementIT {

    private static final String OWN_PASSWORD = "correct-horse-battery";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private UserRepository users;
    @Autowired
    private UserAccountService accounts;

    @Test
    void adminCreatesUserWhoMustChooseOwnPasswordBeforeUsingTheApp() throws Exception {
        String username = uniqueName("op");
        IssuedPassword issued = createUser(username, Role.ROLE_OPERATOR);
        assertThat(issued.username()).isEqualTo(username);

        apiLogin(username, issued.temporaryPassword())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.type").value("urn:jpay:problem:password-change-required"));
        mockMvc.perform(formLogin("/login").user(username).password(issued.temporaryPassword()))
                .andExpect(redirectedUrl("/password/change?expired&username=" + username));

        changeOwnPassword(username, issued.temporaryPassword(), OWN_PASSWORD)
                .andExpect(redirectedUrl("/login?passwordChanged"));

        apiLogin(username, issued.temporaryPassword()).andExpect(status().isUnauthorized());
        String token = bearer(apiLogin(username, OWN_PASSWORD).andExpect(status().isOk()));
        mockMvc.perform(get("/api/v1/payments").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk());
        mockMvc.perform(formLogin("/login").user(username).password(OWN_PASSWORD))
                .andExpect(redirectedUrl("/payments"));
    }

    @Test
    void passwordsNeverReachTheAuditLog() throws Exception {
        String username = uniqueName("audit");
        IssuedPassword issued = createUser(username, Role.ROLE_OPERATOR);
        changeOwnPassword(username, issued.temporaryPassword(), OWN_PASSWORD)
                .andExpect(redirectedUrl("/login?passwordChanged"));

        long leaks = jdbc.sql("""
                        SELECT count(*) FROM audit_log
                        WHERE arguments LIKE :temp OR result LIKE :temp OR arguments LIKE :own OR result LIKE :own
                        """)
                .param("temp", "%" + issued.temporaryPassword() + "%")
                .param("own", "%" + OWN_PASSWORD + "%")
                .query(Long.class).single();
        assertThat(leaks).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM audit_log WHERE action = 'USER_CREATE' AND arguments LIKE :name")
                .param("name", "%" + username + "%").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void disablingUserEndsTheirSessionAndTokenImmediately() throws Exception {
        String username = uniqueName("leaver");
        IssuedPassword issued = createUser(username, Role.ROLE_OPERATOR);
        changeOwnPassword(username, issued.temporaryPassword(), OWN_PASSWORD);
        String token = bearer(apiLogin(username, OWN_PASSWORD));
        MockHttpSession session = (MockHttpSession) mockMvc
                .perform(formLogin("/login").user(username).password(OWN_PASSWORD))
                .andExpect(redirectedUrl("/payments"))
                .andReturn().getRequest().getSession(false);
        mockMvc.perform(get("/merchants").session(session)).andExpect(status().isOk());

        mockMvc.perform(post("/admin/users/{id}/disable", idOf(username)).with(admin()).with(csrf()))
                .andExpect(redirectedUrl("/admin/users"))
                .andExpect(flash().attribute("message", "User disabled and signed out"));

        mockMvc.perform(get("/merchants").session(session)).andExpect(redirectedUrl("/login?expired"));
        mockMvc.perform(get("/api/v1/payments").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isUnauthorized());
        apiLogin(username, OWN_PASSWORD).andExpect(status().isUnauthorized());

        mockMvc.perform(post("/admin/users/{id}/enable", idOf(username)).with(admin()).with(csrf()))
                .andExpect(flash().attribute("message", "User enabled"));
        apiLogin(username, OWN_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void resetPasswordIssuesNewTemporaryPasswordAndRevokesTheOldOne() throws Exception {
        String username = uniqueName("forgot");
        IssuedPassword first = createUser(username, Role.ROLE_OPERATOR);
        changeOwnPassword(username, first.temporaryPassword(), OWN_PASSWORD);
        String token = bearer(apiLogin(username, OWN_PASSWORD));

        IssuedPassword reset = (IssuedPassword) mockMvc
                .perform(post("/admin/users/{id}/reset-password", idOf(username)).with(admin()).with(csrf()))
                .andExpect(redirectedUrl("/admin/users"))
                .andReturn().getFlashMap().get("issued");

        apiLogin(username, OWN_PASSWORD).andExpect(status().isUnauthorized());
        apiLogin(username, reset.temporaryPassword()).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/payments").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminCannotLockThemselvesOut() throws Exception {
        UUID adminId = idOf("admin");

        mockMvc.perform(post("/admin/users/{id}/disable", adminId).with(admin()).with(csrf()))
                .andExpect(flash().attribute("error", "You cannot disable or enable your own account"));
        mockMvc.perform(post("/admin/users/{id}/reset-password", adminId).with(admin()).with(csrf()))
                .andExpect(flash().attribute("error", "Use \"Change password\" for your own account"));

        assertThat(users.findByUsername("admin").orElseThrow().isEnabled()).isTrue();
    }

    @Test
    void invalidOrDuplicateUsernamesAreRejectedOnTheForm() throws Exception {
        String username = uniqueName("dup");
        createUser(username, Role.ROLE_OPERATOR);

        mockMvc.perform(post("/admin/users").with(admin()).with(csrf())
                        .param("username", username.toUpperCase()).param("role", "ROLE_OPERATOR"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("userForm", "username"));
        mockMvc.perform(post("/admin/users").with(admin()).with(csrf())
                        .param("username", "Bad Name!").param("role", "ROLE_OPERATOR"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("userForm", "username"));
    }

    @Test
    void passwordChangeChecksCurrentPasswordAndPolicy() throws Exception {
        String username = uniqueName("policy");
        IssuedPassword issued = createUser(username, Role.ROLE_OPERATOR);

        changeOwnPassword(username, "wrong-password", OWN_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("passwordForm", "currentPassword"));
        changeOwnPassword(username, issued.temporaryPassword(), "short")
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("passwordForm", "newPassword"));
        mockMvc.perform(post("/password/change").with(csrf())
                        .param("username", username)
                        .param("currentPassword", issued.temporaryPassword())
                        .param("newPassword", OWN_PASSWORD)
                        .param("confirmPassword", OWN_PASSWORD + "x"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("passwordForm", "confirmPassword"));

        apiLogin(username, issued.temporaryPassword()).andExpect(status().isForbidden());
    }

    @Test
    void signedInUserCanOnlyChangeTheirOwnPassword() throws Exception {
        String username = uniqueName("self");
        IssuedPassword issued = createUser(username, Role.ROLE_OPERATOR);
        changeOwnPassword(username, issued.temporaryPassword(), OWN_PASSWORD);
        MockHttpSession session = (MockHttpSession) mockMvc
                .perform(formLogin("/login").user(username).password(OWN_PASSWORD))
                .andReturn().getRequest().getSession(false);
        String next = "another-long-password";

        mockMvc.perform(post("/password/change").session(session).with(csrf())
                        // Ignored for a signed-in user: the change always applies to their own account.
                        .param("username", "admin")
                        .param("currentPassword", OWN_PASSWORD)
                        .param("newPassword", next)
                        .param("confirmPassword", next))
                .andExpect(redirectedUrl("/login?passwordChanged"));

        apiLogin(username, next).andExpect(status().isOk());
        apiLogin("admin", "admin123").andExpect(status().isOk());
    }

    @Test
    void consoleAdministratorCommandsFollowTheSameRules() throws Exception {
        String name = uniqueName("Boss");

        assertThatThrownBy(() -> accounts.createAdmin(name, "short"))
                .hasMessage("Use 12 to 72 characters for the password");
        assertThatThrownBy(() -> accounts.setAdminPassword("operator", OWN_PASSWORD))
                .hasMessage("User 'operator' is not an administrator");
        assertThatThrownBy(() -> accounts.setAdminPassword("nobody-at-all", OWN_PASSWORD))
                .hasMessage("There is no user 'nobody-at-all'");

        String stored = accounts.createAdmin(name, OWN_PASSWORD);
        assertThat(stored).isEqualTo(name.toLowerCase());
        apiLogin(stored, OWN_PASSWORD).andExpect(status().isOk());

        // A disabled administrator gets back in with --reset.
        mockMvc.perform(post("/admin/users/{id}/disable", idOf(stored)).with(admin()).with(csrf()))
                .andExpect(flash().attribute("message", "User disabled and signed out"));
        apiLogin(stored, OWN_PASSWORD).andExpect(status().isUnauthorized());
        accounts.setAdminPassword(stored, "a-brand-new-password");
        apiLogin(stored, "a-brand-new-password").andExpect(status().isOk());
    }

    @Test
    void theLoginPageSaysWhyThePersonIsThere() throws Exception {
        mockMvc.perform(formLogin("/login").user("operator").password("wrong"))
                .andExpect(redirectedUrl("/login?error"));

        for (var message : Map.of(
                "error", "Wrong username or password",
                "logout", "logged out",
                "passwordChanged", "Password changed",
                "expired", "Your session has ended").entrySet()) {
            mockMvc.perform(get("/login?" + message.getKey()))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString(message.getValue())));
        }
    }

    @Test
    void nonAdminsCannotCreateUsers() throws Exception {
        String username = uniqueName("sneaky");

        mockMvc.perform(post("/admin/users").with(user("operator").roles("OPERATOR")).with(csrf())
                        .param("username", username).param("role", "ROLE_ADMIN"))
                .andExpect(status().isForbidden());

        assertThat(users.existsByUsername(username)).isFalse();
    }

    private IssuedPassword createUser(String username, Role role) throws Exception {
        return (IssuedPassword) mockMvc.perform(post("/admin/users").with(admin()).with(csrf())
                        .param("username", username).param("role", role.name()))
                .andExpect(redirectedUrl("/admin/users"))
                .andReturn().getFlashMap().get("issued");
    }

    private ResultActions changeOwnPassword(String username, String current, String next) throws Exception {
        return mockMvc.perform(post("/password/change").with(csrf())
                .param("username", username)
                .param("currentPassword", current)
                .param("newPassword", next)
                .param("confirmPassword", next));
    }

    private ResultActions apiLogin(String username, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"username": "%s", "password": "%s"}
                        """.formatted(username, password)));
    }

    private static String bearer(ResultActions login) throws Exception {
        return "Bearer " + JsonPath.read(login.andReturn().getResponse().getContentAsString(), "$.token");
    }

    private UUID idOf(String username) {
        return users.findByUsername(username).orElseThrow().getId();
    }

    private static RequestPostProcessor admin() {
        return user("admin").roles("ADMIN");
    }

    private static String uniqueName(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
