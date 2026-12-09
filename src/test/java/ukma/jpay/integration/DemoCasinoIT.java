package ukma.jpay.integration;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import ukma.jpay.payments.provider.TestCards;
import ukma.jpay.payments.service.MerchantApiKeyService;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The demo casino keeps a player's chips in line with their payments. It calls JPay over real HTTP. */
@IntegrationTest
class DemoCasinoIT {

    private static final String COOKIE = "vyshnia_player";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private MerchantApiKeyService apiKeys;

    @BeforeEach
    void connectTheCasino() throws Exception {
        String admin = AuthTokens.bearer(mockMvc, "admin", TestUsers.ADMIN_PASSWORD);
        UUID merchantId = new JpayApi(mockMvc).createMerchant(admin, "stripe", "liqpay");
        mockMvc.perform(post("/shop/settings").with(user("admin").roles("ADMIN")).with(csrf())
                        .param("apiKey", apiKeys.issue(merchantId)))
                .andExpect(redirectedUrl("/shop/settings"));
    }

    @Test
    void aPaidPackArrivesEvenIfThePlayerNeverClicksBackToTheShop() throws Exception {
        Purchase purchase = buyStack();
        casino(purchase.player()).andExpect(content().string(not(containsString("+500 chips"))));

        pay(purchase);

        casino(purchase.player())
                .andExpect(content().string(containsString("+500 chips")))
                .andExpect(content().string(containsString("paid with Visa •••• 4242")));
        assertThat(balance(purchase)).isEqualTo(1000);
        casino(purchase.player()).andExpect(content().string(not(containsString("+500 chips"))));
        assertThat(balance(purchase)).isEqualTo(1000);
    }

    @Test
    void aRefundTakesTheChipsBack() throws Exception {
        Purchase purchase = buyStack();
        pay(purchase);
        casino(purchase.player());

        refund(purchase);

        casino(purchase.player())
                .andExpect(content().string(containsString("−500 chips")))
                .andExpect(content().string(containsString("Your payment was refunded")));
        assertThat(balance(purchase)).isEqualTo(500);
        casino(purchase.player()).andExpect(content().string(not(containsString("−500 chips"))));
        assertThat(balance(purchase)).isEqualTo(500);
    }

    @Test
    void aRefundTakesOnlyTheChipsThatAreLeft() throws Exception {
        Purchase purchase = buyStack();
        pay(purchase);
        casino(purchase.player());
        jdbc.sql("UPDATE demo_shop_players SET balance = 120 WHERE id = ?").param(playerId(purchase)).update();

        refund(purchase);

        casino(purchase.player())
                .andExpect(content().string(containsString("−120 chips")))
                .andExpect(content().string(containsString("already played the rest")));
        assertThat(balance(purchase)).isZero();
    }

    @Test
    void anotherBrowserCannotClaimThePack() throws Exception {
        Purchase purchase = buyStack();
        pay(purchase);

        mockMvc.perform(get("/shop/return").param("payment_id", purchase.paymentId().toString()))
                .andExpect(redirectedUrl("/shop"));
        Cookie stranger = mockMvc.perform(post("/shop/spin").with(csrf()).cookie(new Cookie(COOKIE, "not-an-id")))
                .andExpect(status().isOk())
                .andExpect(cookie().httpOnly(COOKIE, true))
                .andReturn().getResponse().getCookie(COOKIE);
        casino(stranger).andExpect(content().string(not(containsString("+500 chips"))));

        // An id the casino didn't issue gets a new player, not that id.
        UUID invented = UUID.randomUUID();
        mockMvc.perform(post("/shop/spin").with(csrf()).cookie(new Cookie(COOKIE, invented.toString())))
                .andExpect(cookie().value(COOKIE, not(invented.toString())));
    }

    private record Purchase(Cookie player, UUID paymentId, String payPath) {
    }

    private Purchase buyStack() throws Exception {
        MvcResult result = mockMvc.perform(post("/shop/checkout").with(csrf())
                        .param("pack", "stack").param("currency", "USD"))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        String url = result.getResponse().getRedirectedUrl();
        assertThat(url).contains("/pay/cs_");
        String token = url.substring(url.lastIndexOf('/') + 1);
        UUID paymentId = jdbc.sql("SELECT payment_id FROM checkout_sessions WHERE token = ?").param(token)
                .query(UUID.class).single();
        return new Purchase(result.getResponse().getCookie(COOKIE), paymentId, "/pay/" + token);
    }

    private void pay(Purchase purchase) throws Exception {
        mockMvc.perform(post(purchase.payPath()).with(csrf())
                        .param("email", "player@example.com").param("cardNumber", TestCards.APPROVED)
                        .param("expiry", "12 / 40").param("cvc", "123").param("holderName", "Test Player"))
                .andExpect(redirectedUrl(purchase.payPath()));
    }

    private void refund(Purchase purchase) throws Exception {
        mockMvc.perform(post("/payments/{id}/refund", purchase.paymentId()).with(user("admin").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(redirectedUrl("/payments/" + purchase.paymentId()));
    }

    /** Opens the casino with only the player's cookie: a new web session, as after logging out of JPay. */
    private ResultActions casino(Cookie player) throws Exception {
        return mockMvc.perform(get("/shop").cookie(player)).andExpect(status().isOk());
    }

    private static UUID playerId(Purchase purchase) {
        return UUID.fromString(purchase.player().getValue());
    }

    private int balance(Purchase purchase) {
        return jdbc.sql("SELECT balance FROM demo_shop_players WHERE id = ?").param(playerId(purchase))
                .query(Integer.class).single();
    }
}
