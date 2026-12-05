package ukma.jpay.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import ukma.jpay.support.AuthTokens;
import ukma.jpay.support.IntegrationTest;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class ActuatorSecurityIT {

    @Autowired
    private MockMvc mockMvc;
    private String admin;
    private String user;

    @BeforeEach
    void login() throws Exception {
        admin = AuthTokens.bearer(mockMvc, "admin", "admin123");
        user = AuthTokens.bearer(mockMvc, "operator", "operator123");
    }

    @Test
    void healthAndProbesArePublicWithoutDetails() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        mockMvc.perform(get("/actuator/health/liveness")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/info")).andExpect(status().isOk());
    }

    @Test
    void adminSeesHealthDetails() throws Exception {
        mockMvc.perform(get("/actuator/health").with(httpBasic("admin", "admin123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.db.status").value("UP"));
    }

    @Test
    void managementEndpointsReturn401WithoutCredentials() throws Exception {
        mockMvc.perform(get("/actuator/loggers")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/actuator/loggers/ukma.jpay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"configuredLevel\": \"DEBUG\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/loggers").with(httpBasic("admin", "wrong")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void managementEndpointsReturn403ForUserRole() throws Exception {
        mockMvc.perform(get("/actuator/loggers").header(HttpHeaders.AUTHORIZATION, user))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/metrics").with(httpBasic("operator", "operator123")))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCanChangeLogLevelAtRuntime() throws Exception {
        mockMvc.perform(post("/actuator/loggers/ukma.jpay.payments")
                        .header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"configuredLevel\": \"DEBUG\"}"))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/actuator/loggers/ukma.jpay.payments").with(httpBasic("admin", "admin123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configuredLevel").value("DEBUG"));

        mockMvc.perform(post("/actuator/loggers/ukma.jpay.payments")
                        .header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"configuredLevel\": null}"))
                .andExpect(status().isNoContent());
    }

    @Test
    void businessApiStillRequiresToken() throws Exception {
        mockMvc.perform(get("/api/v1/merchants")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/merchants").header(HttpHeaders.AUTHORIZATION, user))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/merchants").header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isOk());
    }
}
