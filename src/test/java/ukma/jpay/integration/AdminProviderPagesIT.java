package ukma.jpay.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import ukma.jpay.payments.service.ProviderService;
import ukma.jpay.support.IntegrationTest;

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

/**
 * Administrators rename providers and change the order JPay tries them in. Stripe and LiqPay are built into JPay,
 * so these tests change only a provider of their own and leave the real routing alone.
 */
@IntegrationTest
class AdminProviderPagesIT {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private ProviderService providers;

    @Test
    void listIsInRoutingOrder() throws Exception {
        String page = mockMvc.perform(get("/admin/providers").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Providers are built into JPay")))
                .andReturn().getResponse().getContentAsString();

        assertThat(page.indexOf("/admin/providers/stripe/edit"))
                .isPositive()
                .isLessThan(page.indexOf("/admin/providers/liqpay/edit"));
    }

    @Test
    void adminRenamesAndReordersProvider() throws Exception {
        String id = orphan();

        mockMvc.perform(get("/admin/providers/{id}/edit", id).with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"Orphan Pay\"")));
        mockMvc.perform(post("/admin/providers/{id}", id).with(admin()).with(csrf())
                        .param("name", "Orphan Pay").param("priority", "0"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("providerForm", "priority"));
        mockMvc.perform(post("/admin/providers/{id}", id).with(admin()).with(csrf())
                        .param("name", "Orphan Pay").param("priority", "1.5"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Enter a whole number.")))
                .andExpect(content().string(not(containsString("Failed to convert"))));
        mockMvc.perform(post("/admin/providers/{id}", id).with(admin()).with(csrf())
                        .param("name", " ").param("priority", "60"))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("providerForm", "name"));

        mockMvc.perform(post("/admin/providers/{id}", id).with(admin()).with(csrf())
                        .param("name", "Renamed Pay").param("priority", "60"))
                .andExpect(redirectedUrl("/admin/providers"))
                .andExpect(flash().attribute("message", containsString("Saved Renamed Pay.")));

        assertThat(row(id)).containsEntry("name", "Renamed Pay").containsEntry("priority", 60);
        providers.delete(id);
    }

    @Test
    void connectedProvidersCannotBeDeleted() throws Exception {
        mockMvc.perform(get("/admin/providers").with(admin()))
                .andExpect(content().string(not(containsString("/admin/providers/stripe/delete"))))
                .andExpect(content().string(not(containsString("/admin/providers/liqpay/delete"))));

        mockMvc.perform(post("/admin/providers/stripe/delete").with(admin()).with(csrf()))
                .andExpect(redirectedUrl("/admin/providers"))
                .andExpect(flash().attribute("error", containsString("Stripe is built into JPay")));
        assertThat(row("stripe")).containsEntry("name", "Stripe");
    }

    @Test
    void orphanProviderCanBeDeleted() throws Exception {
        String id = orphan();
        mockMvc.perform(get("/admin/providers").with(admin()))
                .andExpect(content().string(containsString("/admin/providers/" + id + "/delete")));

        mockMvc.perform(post("/admin/providers/{id}/delete", id).with(admin()).with(csrf()))
                .andExpect(redirectedUrl("/admin/providers"))
                .andExpect(flash().attribute("message", "Deleted Orphan Pay"));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM payment_providers WHERE id = ?").param(id)
                .query(Long.class).single()).isZero();
    }

    @Test
    void unknownProviderIsNotFound() throws Exception {
        mockMvc.perform(get("/admin/providers/{id}/edit", "nope").with(admin())).andExpect(status().isNotFound());
    }

    /** A provider row without code behind it, as one created through the API would be. */
    private String orphan() {
        String id = "orphan-" + UUID.randomUUID().toString().substring(0, 8);
        providers.create(id, "Orphan Pay", 50);
        return id;
    }

    private Map<String, Object> row(String id) {
        return jdbc.sql("SELECT name, priority FROM payment_providers WHERE id = ?").param(id).query().singleRow();
    }

    private static RequestPostProcessor admin() {
        return user("admin").roles("ADMIN");
    }
}
