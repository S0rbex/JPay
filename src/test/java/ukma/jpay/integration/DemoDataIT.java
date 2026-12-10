package ukma.jpay.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import ukma.jpay.payments.domain.Payment;
import ukma.jpay.payments.domain.PaymentDetails;
import ukma.jpay.payments.domain.PaymentDetails.AttemptSummary;
import ukma.jpay.payments.domain.TransactionStatus;
import ukma.jpay.payments.provider.PaymentProviderClient;
import ukma.jpay.payments.service.MerchantService;
import ukma.jpay.payments.service.PaymentService;
import ukma.jpay.support.TestcontainersConfiguration;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The demo profile's data ({@code demo-data.sql}) is written by hand, past JPay's own rules. These tests check that it
 * still looks like something JPay could have recorded, and that it has every case docs/DEMO.md promises.
 */
@SpringBootTest(properties = "spring.ai.anthropic.api-key=")
@AutoConfigureMockMvc
@ActiveProfiles("demo")
@Import(TestcontainersConfiguration.class)
class DemoDataIT {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private PaymentService payments;
    @Autowired
    private MerchantService merchants;
    @Autowired
    private List<PaymentProviderClient> providers;
    @Autowired
    private JdbcClient jdbc;

    @Test
    void thereIsAPaymentInEveryStatus() {
        assertThat(payments.list()).extracting(details -> details.payment().status())
                .contains(TransactionStatus.values());
    }

    @Test
    void everyPaymentWentToAProviderThatItsMerchantHasAndThatTakesTheCurrency() {
        assertThat(payments.list()).allSatisfy(details -> {
            Payment payment = details.payment();
            assertThat(merchants.get(details.merchant().id()).providerIds()).contains(payment.providerId());
            assertThat(providers).anyMatch(provider ->
                    provider.providerId().equals(payment.providerId()) && provider.supports(payment.currency()));
        });
    }

    @Test
    void theLastAttemptExplainsThePaymentsStatus() {
        assertThat(payments.list()).allSatisfy(details -> {
            Payment payment = details.payment();
            String last = details.attempts().isEmpty() ? "none" : details.attempts().getLast().result();
            assertThat(last).as(payment.merchantReference()).isIn(switch (payment.status()) {
                case INITIATED -> List.of("none", "FAILED");
                case PROCESSING -> List.of("SUBMITTED");
                case SUCCEEDED, REFUNDED -> List.of("SUCCEEDED");
                case FAILED -> List.of("FAILED");
            });
            if (!details.attempts().isEmpty()) {
                assertThat(details.attempts().getLast().provider().id()).isEqualTo(payment.providerId());
            }
            assertThat(details.attempts()).extracting(AttemptSummary::createdAt)
                    .allMatch(tried -> !tried.isBefore(payment.createdAt()));
        });
    }

    @Test
    void everyPaymentAndDocumentPageOpens() throws Exception {
        for (PaymentDetails details : payments.list()) {
            open("/payments/" + details.payment().id(), details.payment().merchantReference());
        }
        for (UUID id : jdbc.sql("SELECT id FROM image_analyses").query(UUID.class).list()) {
            open("/documents/" + id, "example-");
        }
        open("/payments?status=attention", "Showing 2 of 16");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            20000006-0000-4000-8000-000000000000 | Not needed
            20000004-0000-4000-8000-000000000000 | Doesn't accept EUR
            20000015-0000-4000-8000-000000000000 | Skipped: doesn't accept UAH
            20000007-0000-4000-8000-000000000000 | Tried first, didn't answer
            """, quoteCharacter = '"')
    void theRouteSaysWhyTheOtherProviderWasNotUsed(UUID paymentId, String reason) throws Exception {
        String page = mockMvc.perform(get("/payments/{id}", paymentId).with(user("operator").roles("OPERATOR")))
                .andReturn().getResponse().getContentAsString().replace("&#39;", "'");
        assertThat(page).contains(reason);
        assertThat(page.contains("Not needed")).isEqualTo(reason.equals("Not needed"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            cs_demo_open        | Pay with card
            cs_demo_declined    | Your card was declined.
            cs_demo_stripe_down | We couldn't reach the payment network.
            cs_demo_stuck       | Payment sent for confirmation
            cs_demo_paid        | Payment complete
            cs_demo_refunded    | This payment was refunded
            cs_demo_expired     | This payment link has expired
            """, quoteCharacter = '"')
    void checkoutLinksShowTheirState(String token, String text) throws Exception {
        mockMvc.perform(get("/pay/{token}", token))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(text.replace("'", "&#39;"))));
    }

    @ParameterizedTest
    @CsvSource({
            "jpay_sk_demoShopKey_2026_onlyForLocalDemos, 20000015-0000-4000-8000-000000000000",
            "jpay_sk_bookShopKey_2026_onlyForLocalDemos, 20000008-0000-4000-8000-000000000000",
            "jpay_sk_tripShopKey_2026_onlyForLocalDemos, 20000016-0000-4000-8000-000000000000"
    })
    void eachMerchantKeyReadsItsOwnPayment(String key, UUID paymentId) throws Exception {
        mockMvc.perform(get("/api/v1/checkout/sessions/{id}", paymentId).header("Authorization", "Bearer " + key))
                .andExpect(status().isOk());
    }

    @Test
    void staffAccountsShowTheThreeKindsOfLogin() throws Exception {
        mockMvc.perform(formLogin().user("operator").password("operator123"))
                .andExpect(redirectedUrl("/payments"));
        mockMvc.perform(formLogin().user("iryna").password("Welcome2JPay2026"))
                .andExpect(redirectedUrlPattern("/password/change?*"));
        mockMvc.perform(formLogin().user("maksym").password("operator123"))
                .andExpect(redirectedUrl("/login?error"));
    }

    private void open(String url, String text) throws Exception {
        mockMvc.perform(get(url).with(user("operator").roles("OPERATOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(text)));
    }
}
