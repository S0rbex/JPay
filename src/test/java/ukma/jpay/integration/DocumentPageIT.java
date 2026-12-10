package ukma.jpay.integration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import ukma.jpay.support.IntegrationTest;
import ukma.jpay.support.StubChatModel;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The Documents page: staff upload an image of a payment document and read what the (stubbed) model saw. */
@IntegrationTest
class DocumentPageIT {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private StubChatModel model;

    @BeforeEach
    void setUp() {
        model.reset();
    }

    @Test
    void operatorUploadsADocumentAndSeesWhatTheAiRead() throws Exception {
        String location = upload("page-receipt.png", "image/png", ImageAnalysisIT.PNG)
                .andExpect(redirectedUrlPattern("/documents/*"))
                .andReturn().getResponse().getRedirectedUrl();

        mockMvc.perform(get(location).with(user("operator").roles("OPERATOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Read by AI")))
                .andExpect(content().string(containsString("Kyiv Coffee Roasters")))
                .andExpect(content().string(containsString("125.50 UAH")))
                .andExpect(content().string(containsString("Visa card ending 4242")))
                .andExpect(content().string(containsString("2026-11-28 09:41")))
                .andExpect(content().string(containsString("High, 93%")));
        mockMvc.perform(get("/documents").with(user("operator").roles("OPERATOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("page-receipt.png")))
                .andExpect(content().string(containsString("Read document")));
    }

    @Test
    void whenTheAiFailsThePageSaysToCheckTheDocumentByHand() throws Exception {
        model.fail(new IllegalStateException("model is overloaded"));

        String location = upload("page-blurry.png", "image/png", ImageAnalysisIT.PNG)
                .andExpect(redirectedUrlPattern("/documents/*"))
                .andReturn().getResponse().getRedirectedUrl();

        mockMvc.perform(get(location).with(user("operator").roles("OPERATOR")))
                .andExpect(content().string(containsString("The AI couldn't read this file")))
                .andExpect(content().string(containsString("model is overloaded")));
        mockMvc.perform(get("/documents").with(user("admin").roles("ADMIN")))
                .andExpect(content().string(containsString("Not read: check it yourself")));
    }

    @Test
    void aFileThatIsNotAnImageIsTurnedAwayWithAHint() throws Exception {
        upload("notes.txt", "text/plain", "just text".getBytes(StandardCharsets.UTF_8))
                .andExpect(redirectedUrl("/documents"))
                .andExpect(flash().attribute("error", containsString("For a PDF, upload a screenshot")));
        upload("empty.png", "image/png", new byte[0])
                .andExpect(redirectedUrl("/documents"))
                .andExpect(flash().attribute("error", "Choose an image of the document first."));
        mockMvc.perform(multipart("/documents").with(user("operator").roles("OPERATOR")).with(csrf()))
                .andExpect(redirectedUrl("/documents"))
                .andExpect(flash().attribute("error", "Choose an image of the document first."));
    }

    @Test
    void uploadsNeedASignedInStaffMemberAndACsrfToken() throws Exception {
        mockMvc.perform(multipart("/documents")
                        .file(new MockMultipartFile("file", "r.png", "image/png", ImageAnalysisIT.PNG))
                        .with(user("operator").roles("OPERATOR")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/documents"))
                .andExpect(redirectedUrl("/login"));
        mockMvc.perform(get("/documents/{id}", UUID.randomUUID()).with(user("operator").roles("OPERATOR")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/payments").with(user("operator").roles("OPERATOR")))
                .andExpect(content().string(matchesPattern("(?s).*href=\"/documents\"[^>]*>Documents</a>.*")));
    }

    private ResultActions upload(String fileName, String contentType, byte[] bytes) throws Exception {
        return mockMvc.perform(multipart("/documents")
                .file(new MockMultipartFile("file", fileName, contentType, bytes))
                .with(user("operator").roles("OPERATOR"))
                .with(csrf()));
    }
}
