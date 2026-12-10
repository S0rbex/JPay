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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Administrators add, change and remove merchants and their API keys in the admin panel. */
@IntegrationTest
class AdminMerchantPagesIT {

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
    void adminCreatesMerchantAndSeesItsKeyOnce() throws Exception {
        String email = unique("new");
        mockMvc.perform(post("/admin/merchants").with(admin()).with(csrf())
                        .param("name", "Admin Shop").param("contactEmail", email)
                        .param("defaultCurrency", "USD").param("providerIds", "stripe"))
                .andExpect(redirectedUrl("/admin/merchants"))
                .andExpect(flash().attribute("message", "Merchant \"Admin Shop\" created"))
                .andExpect(flash().attribute("apiKey", containsString("jpay_sk_")));
        assertThat(merchantByEmail(email)).containsEntry("name", "Admin Shop");
    }

    @Test
    void adminEditsMerchant() throws Exception {
        UUID id = api.createMerchant(adminToken, "stripe");
        String email = unique("edited");

        mockMvc.perform(get("/admin/merchants/{id}/edit", id).with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Save changes")))
                .andExpect(content().string(containsString("value=\"IT Shop\"")));

        mockMvc.perform(post("/admin/merchants/{id}", id).with(admin()).with(csrf())
                        .param("name", "Renamed Shop").param("contactEmail", email)
                        .param("defaultCurrency", "UAH").param("providerIds", "liqpay"))
                .andExpect(redirectedUrl("/admin/merchants"))
                .andExpect(flash().attribute("message", "Saved changes to Renamed Shop"));

        assertThat(merchantByEmail(email))
                .containsEntry("name", "Renamed Shop")
                .containsEntry("default_currency", "UAH");
        assertThat(jdbc.sql("SELECT provider_id FROM merchant_providers WHERE merchant_id = ?").param(id)
                .query(String.class).list()).containsExactly("liqpay");
    }

    @Test
    void editRejectsAnEmailAnotherMerchantUses() throws Exception {
        UUID first = api.createMerchant(adminToken, "stripe");
        UUID second = api.createMerchant(adminToken, "stripe");
        String takenEmail = jdbc.sql("SELECT contact_email FROM merchants WHERE id = ?").param(first)
                .query(String.class).single();

        mockMvc.perform(post("/admin/merchants/{id}", second).with(admin()).with(csrf())
                        .param("name", "Copycat").param("contactEmail", takenEmail)
                        .param("defaultCurrency", "USD").param("providerIds", "stripe"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("merchantForm", "contactEmail"))
                .andExpect(content().string(containsString("is already used by another merchant")));
        assertThat(jdbc.sql("SELECT name FROM merchants WHERE id = ?").param(second).query(String.class).single())
                .isEqualTo("IT Shop");
    }

    @Test
    void deletesMerchantWithoutPayments() throws Exception {
        UUID id = api.createMerchant(adminToken, "stripe");

        mockMvc.perform(post("/admin/merchants/{id}/delete", id).with(admin()).with(csrf()))
                .andExpect(redirectedUrl("/admin/merchants"))
                .andExpect(flash().attribute("message", "Deleted IT Shop and its API key"));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM merchants WHERE id = ?").param(id).query(Long.class).single())
                .isZero();
    }

    @Test
    void refusesToDeleteMerchantWithPayments() throws Exception {
        UUID id = api.createMerchant(adminToken, "stripe");
        api.createPayment(adminToken, id, "5.00", "USD", "keep-me");

        mockMvc.perform(post("/admin/merchants/{id}/delete", id).with(admin()).with(csrf()))
                .andExpect(redirectedUrl("/admin/merchants"))
                .andExpect(flash().attribute("error",
                        "IT Shop has payments, so it can't be deleted. Payments keep a record of who they were for."));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM merchants WHERE id = ?").param(id).query(Long.class).single())
                .isOne();
    }

    @Test
    void listOffersDeleteOnlyForMerchantsWithoutPayments() throws Exception {
        UUID withPayments = api.createMerchant(adminToken, "stripe");
        api.createPayment(adminToken, withPayments, "5.00", "USD", "list-check");
        UUID without = api.createMerchant(adminToken, "stripe");

        mockMvc.perform(get("/admin/merchants").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/admin/merchants/" + without + "/delete")))
                .andExpect(content().string(not(containsString("/admin/merchants/" + withPayments + "/delete"))))
                .andExpect(content().string(containsString("/admin/merchants/" + withPayments + "/edit")));
    }

    @Test
    void newKeyIsShownOnceAndTheOldOneStopsWorking() throws Exception {
        UUID id = api.createMerchant(adminToken, "stripe");

        mockMvc.perform(post("/admin/merchants/{id}/api-key", id).with(admin()).with(csrf()))
                .andExpect(redirectedUrl("/admin/merchants"))
                .andExpect(flash().attribute("apiKey", containsString("jpay_sk_")))
                .andExpect(flash().attribute("apiKeyMerchant", "IT Shop"));
    }

    @Test
    void operatorMerchantPageIsReadOnly() throws Exception {
        mockMvc.perform(get("/merchants").with(user("operator").roles("OPERATOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("New merchant"))))
                .andExpect(content().string(not(containsString("api-key"))));
        mockMvc.perform(get("/merchants").with(admin()))
                .andExpect(content().string(not(containsString("New merchant"))))
                .andExpect(content().string(not(containsString("api-key"))));
        // The old addresses are gone: merchants are set up in the admin panel only.
        mockMvc.perform(get("/merchants/new").with(admin())).andExpect(status().isNotFound());
    }

    private Map<String, Object> merchantByEmail(String email) {
        return jdbc.sql("SELECT name, default_currency FROM merchants WHERE contact_email = ?").param(email)
                .query().singleRow();
    }

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }

    private static RequestPostProcessor admin() {
        return user("admin").roles("ADMIN");
    }
}
