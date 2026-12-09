package ukma.jpay.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import ukma.jpay.payments.service.MerchantApiKeyService;
import ukma.jpay.support.AuthTokens;
import ukma.jpay.support.IntegrationTest;
import ukma.jpay.support.JpayApi;
import ukma.jpay.support.StubChatModel;
import ukma.jpay.support.TestUsers;

import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole chain of the AI analysis feature: multipart upload through MockMvc, validation, the image reaching
 * the (stubbed) model through ChatClient, the answer mapped into a record, and the row in PostgreSQL.
 */
@IntegrationTest
class ImageAnalysisIT {

    /** A real 1x1 PNG. */
    static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");
    /** A real 1x1 GIF. */
    static final byte[] GIF = Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private StubChatModel model;
    @Autowired
    private MerchantApiKeyService apiKeys;
    private String operator;

    @BeforeEach
    void setUp() throws Exception {
        model.reset();
        operator = AuthTokens.bearer(mockMvc, "operator", TestUsers.OPERATOR_PASSWORD);
    }

    @Test
    void uploadedImageReachesTheModelAndItsStructuredAnswerIsStored() throws Exception {
        String body = upload(operator, "receipt.png", "image/png", PNG)
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, containsString("/api/v1/analyses/")))
                .andExpect(jsonPath("$.status").value("ANALYZED"))
                .andExpect(jsonPath("$.fileName").value("receipt.png"))
                .andExpect(jsonPath("$.contentType").value("image/png"))
                .andExpect(jsonPath("$.sizeBytes").value(PNG.length))
                .andExpect(jsonPath("$.result.documentType").value("RECEIPT"))
                .andExpect(jsonPath("$.result.merchantName").value("Kyiv Coffee Roasters"))
                .andExpect(jsonPath("$.result.totalAmount").value(125.50))
                .andExpect(jsonPath("$.result.currency").value("UAH"))
                .andExpect(jsonPath("$.model").value("claude-opus-5-5"))
                .andExpect(jsonPath("$.error").value(nullValue()))
                .andExpect(jsonPath("$.uploadedBy").value("operator"))
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(body, "$.id"));

        // What reached the model: the instructions, the request and the image itself.
        assertThat(model.prompts()).hasSize(1);
        Prompt prompt = model.prompts().getFirst();
        assertThat(prompt.getSystemMessage().getText()).contains("payment orchestration service");
        UserMessage user = prompt.getUserMessage();
        assertThat(user.getText()).contains("Analyse the payment document in this image.");
        assertThat(user.getMedia()).singleElement().satisfies(media -> {
            assertThat(media.getMimeType().toString()).isEqualTo("image/png");
            assertThat(media.getDataAsByteArray()).isEqualTo(PNG);
        });

        // What was stored: one row, with the structured result queryable as jsonb.
        Map<String, Object> row = jdbc.sql("""
                        SELECT file_name, content_type, size_bytes, status, model, uploaded_by, error_message,
                               processing_time_ms, result->>'merchantName' AS merchant,
                               (result->>'totalAmount')::numeric AS total, result->>'documentType' AS kind
                        FROM image_analyses WHERE id = ?
                        """)
                .param(id).query().singleRow();
        assertThat(row)
                .containsEntry("file_name", "receipt.png")
                .containsEntry("content_type", "image/png")
                .containsEntry("size_bytes", (long) PNG.length)
                .containsEntry("status", "ANALYZED")
                .containsEntry("model", "claude-opus-5-5")
                .containsEntry("uploaded_by", "operator")
                .containsEntry("merchant", "Kyiv Coffee Roasters")
                .containsEntry("kind", "RECEIPT");
        assertThat(row.get("error_message")).isNull();
        assertThat(((Number) row.get("total")).doubleValue()).isEqualTo(125.50);
        assertThat((Long) row.get("processing_time_ms")).isNotNegative();
    }

    @Test
    void whenTheModelFailsTheFallbackIsStoredAndReturned() throws Exception {
        model.fail(new IllegalStateException("model is overloaded"));

        String body = upload(operator, "blurry.png", "image/png", PNG)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FALLBACK"))
                .andExpect(jsonPath("$.result.documentType").value("UNKNOWN"))
                .andExpect(jsonPath("$.result.confidence").value(0.0))
                .andExpect(jsonPath("$.error").value(containsString("model is overloaded")))
                .andReturn().getResponse().getContentAsString();

        Map<String, Object> row = jdbc.sql("""
                        SELECT status, error_message, result->>'documentType' AS kind FROM image_analyses WHERE id = ?
                        """)
                .param(UUID.fromString(JsonPath.read(body, "$.id"))).query().singleRow();
        assertThat(row).containsEntry("status", "FALLBACK").containsEntry("kind", "UNKNOWN");
        assertThat((String) row.get("error_message")).contains("model is overloaded");
    }

    @Test
    void anAnswerThatIsNotTheExpectedJsonAlsoFallsBack() throws Exception {
        model.answer("Sorry, I can't make out anything in this picture.");

        upload(operator, "photo.png", "image/png", PNG)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FALLBACK"))
                .andExpect(jsonPath("$.error").isNotEmpty());
    }

    @Test
    void invalidUploadsAreRejectedBeforeReachingTheModelOrTheDatabase() throws Exception {
        long before = rowCount();
        byte[] text = "not an image".getBytes();
        byte[] tooLarge = Arrays.copyOf(PNG, 6 * 1024 * 1024);

        upload(operator, "notes.png", "image/png", text)
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.type").value("urn:jpay:problem:unsupported-file-type"))
                .andExpect(jsonPath("$.allowedTypes[0]").value("image/jpeg"));
        upload(operator, "notes.txt", "text/plain", text).andExpect(status().isUnsupportedMediaType());
        upload(operator, "receipt.jpg", "image/jpeg", PNG)
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.detail").value("The file was sent as image/jpeg but its content is image/png"));
        upload(operator, "empty.png", "image/png", new byte[0])
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:jpay:problem:empty-file"));
        upload(operator, "huge.png", "image/png", tooLarge)
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.type").value("urn:jpay:problem:file-too-large"))
                .andExpect(jsonPath("$.maxBytes").value(5 * 1024 * 1024));
        mockMvc.perform(multipart("/api/v1/analyses").header(HttpHeaders.AUTHORIZATION, operator))
                .andExpect(status().isBadRequest());

        assertThat(rowCount()).isEqualTo(before);
        assertThat(model.prompts()).isEmpty();
    }

    @Test
    void historyIsPagedNewestFirstAndFilteredByStatusAndContentType() throws Exception {
        // Only this test uploads GIFs, so filtering by image/gif isolates its rows.
        for (int i = 1; i <= 3; i++) {
            upload(operator, "gif-" + i + ".gif", "image/gif", GIF).andExpect(status().isCreated());
        }
        model.fail(new IllegalStateException("timeout"));
        upload(operator, "gif-fallback.gif", "image/gif", GIF).andExpect(status().isCreated());

        history("contentType=image/gif&size=2&page=0")
                .andExpect(jsonPath("$.totalItems").value(4))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].fileName").value("gif-fallback.gif"))
                .andExpect(jsonPath("$.items[1].fileName").value("gif-3.gif"));
        history("contentType=image/gif&size=2&page=1")
                .andExpect(jsonPath("$.items[0].fileName").value("gif-2.gif"))
                .andExpect(jsonPath("$.items[1].fileName").value("gif-1.gif"));
        history("contentType=image/gif&status=FALLBACK")
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].fileName").value("gif-fallback.gif"))
                .andExpect(jsonPath("$.items[0].error").value("IllegalStateException: timeout"));
        history("contentType=image/gif&status=ANALYZED").andExpect(jsonPath("$.totalItems").value(3));

        mockMvc.perform(get("/api/v1/analyses").param("size", "0").header(HttpHeaders.AUTHORIZATION, operator))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/analyses").param("status", "BOGUS").header(HttpHeaders.AUTHORIZATION, operator))
                .andExpect(status().isBadRequest());
    }

    @Test
    void oneAnalysisCanBeReadAndAnUnknownIdIs404() throws Exception {
        String body = upload(operator, "one.png", "image/png", PNG).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");

        mockMvc.perform(get("/api/v1/analyses/{id}", id).header(HttpHeaders.AUTHORIZATION, operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fileName").value("one.png"));
        mockMvc.perform(get("/api/v1/analyses/{id}", UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, operator))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("urn:jpay:problem:analysis-not-found"));
    }

    @Test
    void onlyStaffUploadAndReadTheHistory() throws Exception {
        String admin = AuthTokens.bearer(mockMvc, "admin", TestUsers.ADMIN_PASSWORD);
        String merchantKey = "Bearer " + apiKeys.issue(new JpayApi(mockMvc).createMerchant(admin, "stripe"));
        long before = rowCount();

        upload(merchantKey, "merchant.png", "image/png", PNG).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/analyses").header(HttpHeaders.AUTHORIZATION, merchantKey))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/analyses")).andExpect(status().isUnauthorized());
        assertThat(rowCount()).isEqualTo(before);

        upload(admin, "admin.png", "image/png", PNG).andExpect(status().isCreated());
    }

    private ResultActions upload(String bearer, String fileName, String contentType, byte[] bytes)
            throws Exception {
        return mockMvc.perform(multipart("/api/v1/analyses")
                .file(new MockMultipartFile("file", fileName, contentType, bytes))
                .header(HttpHeaders.AUTHORIZATION, bearer));
    }

    private ResultActions history(String query) throws Exception {
        return mockMvc.perform(get("/api/v1/analyses?" + query).header(HttpHeaders.AUTHORIZATION, operator))
                .andExpect(status().isOk());
    }

    private long rowCount() {
        return jdbc.sql("SELECT count(*) FROM image_analyses").query(Long.class).single();
    }
}
