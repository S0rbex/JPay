package ukma.casino;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The casino against a fake JPay over real HTTP: chips follow the payments JPay reports. */
@SpringBootTest
@AutoConfigureMockMvc
class CasinoFlowTest {

    private static final String COOKIE = PlayerCookie.NAME;
    private static final FakeJpay JPAY = FakeJpay.start();

    @DynamicPropertySource
    static void useTheFakeJpay(DynamicPropertyRegistry registry) {
        registry.add("casino.jpay.url", JPAY::url);
        registry.add("casino.jpay.api-key", () -> FakeJpay.API_KEY);
    }

    @AfterAll
    static void stopTheFakeJpay() {
        JPAY.close();
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ChipWallet wallet;

    @Test
    void buyingChipsOpensAJpayCheckoutThatComesBackToTheCasino() throws Exception {
        buyStack();

        assertThat(JPAY.opened.getLast())
                .contains("\"amount\":20.00", "\"currency\":\"USD\"", "\"description\":\"500 chips (Stack)\"",
                        "\"returnUrl\":\"http://localhost/return\"");
    }

    @Test
    void aPaidPackArrivesEvenIfThePlayerNeverComesBack() throws Exception {
        Purchase purchase = buyStack();
        casino(purchase.player()).andExpect(content().string(not(containsString("+500 chips"))));

        JPAY.set(purchase.paymentId(), "SUCCEEDED", null);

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
        JPAY.set(purchase.paymentId(), "SUCCEEDED", null);
        casino(purchase.player());

        JPAY.set(purchase.paymentId(), "REFUNDED", null);

        casino(purchase.player())
                .andExpect(content().string(containsString("−500 chips")))
                .andExpect(content().string(containsString("Your payment was refunded")));
        assertThat(balance(purchase)).isEqualTo(500);
    }

    @Test
    void theReturnPageExplainsADeclinedCard() throws Exception {
        Purchase purchase = buyStack();
        JPAY.set(purchase.paymentId(), "INITIATED", "Your card was declined.");

        mockMvc.perform(get("/return").param("payment_id", purchase.paymentId().toString()))
                .andExpect(redirectedUrl("/"))
                .andExpect(flash().attribute("problem", "No chips yet: Your card was declined."))
                .andExpect(flash().attribute("retryUrl", FakeJpay.PAY_PAGE + "cs_" + purchase.paymentId()));
    }

    @Test
    void aSpinCostsTheBetAndPaysTheWin() throws Exception {
        MvcResult result = mockMvc.perform(post("/spin"))
                .andExpect(status().isOk())
                .andExpect(cookie().httpOnly(COOKIE, true))
                .andReturn();

        String json = result.getResponse().getContentAsString();
        int win = JsonPath.read(json, "$.win");
        assertThat((boolean) JsonPath.read(json, "$.ok")).isTrue();
        assertThat((int) JsonPath.read(json, "$.balance")).isEqualTo(500 - SlotMachine.BET + win);
    }

    @Test
    void anotherWebsiteCannotBuyChipsOrSpin() throws Exception {
        int opened = JPAY.opened.size();

        mockMvc.perform(post("/checkout").header("Sec-Fetch-Site", "cross-site")
                        .param("pack", "stack").param("currency", "USD"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/spin").header("Sec-Fetch-Site", "cross-site"))
                .andExpect(status().isForbidden());

        assertThat(JPAY.opened).hasSize(opened);
    }

    private record Purchase(Cookie player, UUID paymentId) {
    }

    private Purchase buyStack() throws Exception {
        MvcResult result = mockMvc.perform(post("/checkout").header("Sec-Fetch-Site", "same-origin")
                        .param("pack", "stack").param("currency", "USD"))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        String url = result.getResponse().getRedirectedUrl();
        assertThat(url).startsWith(FakeJpay.PAY_PAGE + "cs_");
        UUID paymentId = UUID.fromString(url.substring((FakeJpay.PAY_PAGE + "cs_").length()));
        return new Purchase(result.getResponse().getCookie(COOKIE), paymentId);
    }

    /** Opens the casino's page with only the player's cookie, as on a later visit. */
    private ResultActions casino(Cookie player) throws Exception {
        return mockMvc.perform(get("/").cookie(player)).andExpect(status().isOk());
    }

    private int balance(Purchase purchase) {
        return wallet.balance(UUID.fromString(purchase.player().getValue()));
    }
}
