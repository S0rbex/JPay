package ukma.jpay.analysis.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentPageControllerTest {

    @Test
    void sizesReadLikeAFileManagerShowsThem() {
        assertThat(DocumentPageController.size(900)).isEqualTo("900 bytes");
        assertThat(DocumentPageController.size(348_160)).isEqualTo("340 KB");
        assertThat(DocumentPageController.size(5L * 1024 * 1024)).isEqualTo("5 MB");
        assertThat(DocumentPageController.size(1_258_291)).isEqualTo("1.2 MB");
    }

    @Test
    void confidenceIsALevelAndAPercentage() {
        assertThat(DocumentPageController.confidence(0.93)).isEqualTo("High, 93%");
        assertThat(DocumentPageController.confidence(0.5)).isEqualTo("Medium, 50%");
        assertThat(DocumentPageController.confidence(0.1)).isEqualTo("Low, 10%");
        assertThat(DocumentPageController.confidence(0.0)).isEqualTo("Low, 0%");
    }
}
