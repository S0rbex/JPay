package ukma.jpay.analysis;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import ukma.jpay.support.AuthTokens;
import ukma.jpay.support.StubChatModel;
import ukma.jpay.support.TestUsers;
import ukma.jpay.support.TestcontainersConfiguration;

import java.util.Base64;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The real Spring AI Anthropic integration (official Anthropic Java SDK inside), with WireMock standing in for
 * api.anthropic.com: checks what actually goes over the wire for {@code .media(...)} and how the Messages API
 * answer comes back through {@code .entity(...)}.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.sql.init.mode=always",
                "jpay.security.bootstrap-admin.password=" + TestUsers.ADMIN_PASSWORD,
                "spring.ai.anthropic.api-key=test-key",
                "spring.ai.anthropic.max-retries=0"
        })
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestUsers.class})
class AnthropicWireIT {

    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");

    @RegisterExtension
    static WireMockExtension anthropic = WireMockExtension.newInstance().options(options().dynamicPort()).build();

    @DynamicPropertySource
    static void anthropicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.ai.anthropic.base-url", anthropic::baseUrl);
    }

    @Autowired
    private MockMvc mockMvc;
    private String operator;

    @BeforeEach
    void setUp() throws Exception {
        anthropic.resetAll();
        operator = AuthTokens.bearer(mockMvc, "operator", TestUsers.OPERATOR_PASSWORD);
    }

    @Test
    void imageGoesToClaudeAsAnImageBlockAndTheJsonAnswerIsMapped() throws Exception {
        anthropic.stubFor(post(urlPathEqualTo("/v1/messages")).willReturn(okJson(messageWithText(StubChatModel.RECEIPT_JSON))));

        upload()
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ANALYZED"))
                .andExpect(jsonPath("$.result.merchantName").value("Kyiv Coffee Roasters"))
                .andExpect(jsonPath("$.result.paymentMethod").value("Visa card ending 4242"));

        List<LoggedRequest> requests = anthropic.findAll(postRequestedFor(urlPathEqualTo("/v1/messages")));
        assertThat(requests).hasSize(1);
        LoggedRequest request = requests.getFirst();
        String body = request.getBodyAsString();

        // With API version 2026-10-21 the SDK sends API keys as a bearer token.
        assertThat(request.getHeader("Authorization")).isEqualTo("Bearer test-key");
        assertThat((String) JsonPath.read(body, "$.model")).isEqualTo("claude-opus-5-5");
        assertThat((Integer) JsonPath.read(body, "$.max_tokens")).isEqualTo(16000);
        // Claude Opus 5.5 rejects sampling parameters, so none may be sent.
        assertThat(body).doesNotContain("\"temperature\"", "\"top_p\"", "\"top_k\"");
        assertThat(body).contains("payment orchestration service");

        List<String> mediaTypes = JsonPath.read(body, "$.messages[0].content[?(@.type == 'image')].source.media_type");
        List<String> data = JsonPath.read(body, "$.messages[0].content[?(@.type == 'image')].source.data");
        assertThat(mediaTypes).containsExactly("image/png");
        assertThat(data).containsExactly(Base64.getEncoder().encodeToString(PNG));
        List<String> texts = JsonPath.read(body, "$.messages[0].content[?(@.type == 'text')].text");
        // The request text plus the JSON schema Spring AI adds for .entity(PaymentDocumentAnalysis.class).
        assertThat(String.join("\n", texts)).contains("Analyse the payment document in this image.", "documentType");
    }

    @Test
    void anApiErrorFromClaudeIsStoredAsTheFallback() throws Exception {
        anthropic.stubFor(post(urlPathEqualTo("/v1/messages")).willReturn(aResponse()
                .withStatus(529)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"type\": \"error\", \"error\": {\"type\": \"overloaded_error\", \"message\": \"Overloaded\"}}")));

        upload()
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FALLBACK"))
                .andExpect(jsonPath("$.result.documentType").value("UNKNOWN"))
                .andExpect(jsonPath("$.error").value(containsString("Overloaded")));
    }

    private ResultActions upload() throws Exception {
        return mockMvc.perform(multipart("/api/v1/analyses")
                .file(new MockMultipartFile("file", "receipt.png", "image/png", PNG))
                .header(HttpHeaders.AUTHORIZATION, operator));
    }

    /** A Messages API response whose only content is one text block. */
    private static String messageWithText(String text) {
        String escaped = text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
        return """
                {"id": "msg_test", "type": "message", "role": "assistant", "model": "claude-opus-5-5",
                 "content": [{"type": "text", "text": "%s"}],
                 "stop_reason": "end_turn", "stop_sequence": null,
                 "usage": {"input_tokens": 1200, "output_tokens": 90}}
                """.formatted(escaped);
    }
}
