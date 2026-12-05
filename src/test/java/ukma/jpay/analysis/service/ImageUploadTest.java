package ukma.jpay.analysis.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import ukma.jpay.analysis.domain.ImageFormat;
import ukma.jpay.analysis.error.InvalidUploadException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageUploadTest {

    private static final long LIMIT = 1024;
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F'};
    private static final byte[] GIF = "GIF89a....".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] WEBP = "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII);

    @Test
    void formatIsRecognisedByContentNotByName() {
        assertThat(ImageFormat.detect(PNG)).contains(ImageFormat.PNG);
        assertThat(ImageFormat.detect(JPEG)).contains(ImageFormat.JPEG);
        assertThat(ImageFormat.detect(GIF)).contains(ImageFormat.GIF);
        assertThat(ImageFormat.detect(WEBP)).contains(ImageFormat.WEBP);
        assertThat(ImageFormat.detect("RIFF\0\0\0\0WAVEfmt ".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(ImageFormat.detect("<?php echo 1;".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(ImageFormat.detect(new byte[]{(byte) 0x89, 'P'})).isEmpty();
    }

    @Test
    void validImageIsAcceptedWithItsDetectedFormat() {
        ImageUpload upload = ImageUpload.of("receipt.png", "image/png", PNG, LIMIT);

        assertThat(upload.format()).isEqualTo(ImageFormat.PNG);
        assertThat(upload.size()).isEqualTo(PNG.length);
        assertThat(upload.fileName()).isEqualTo("receipt.png");
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {"null", "application/octet-stream", "image/jpg", "IMAGE/JPEG; charset=x"})
    void missingGenericOrAliasContentTypesAreAccepted(String declaredType) {
        assertThat(ImageUpload.of("photo.jpg", declaredType, JPEG, LIMIT).format()).isEqualTo(ImageFormat.JPEG);
    }

    @Test
    void invalidUploadsAreRejectedWithTheirReason() {
        assertThatThrownBy(() -> ImageUpload.of("a.png", "image/png", new byte[0], LIMIT))
                .isInstanceOf(InvalidUploadException.class).hasMessage("Choose a non-empty image file");
        assertThatThrownBy(() -> ImageUpload.of("a.png", "image/png", new byte[(int) LIMIT + 1], LIMIT))
                .isInstanceOf(InvalidUploadException.class).hasMessage("The file has 1025 bytes; the limit is 1024");
        assertThatThrownBy(() -> ImageUpload.of("a.png", "image/png", "hello".getBytes(), LIMIT))
                .isInstanceOf(InvalidUploadException.class).hasMessageContaining("not a JPEG, PNG, GIF or WebP");
        assertThatThrownBy(() -> ImageUpload.of("a.gif", "image/gif", PNG, LIMIT))
                .isInstanceOf(InvalidUploadException.class)
                .hasMessage("The file was sent as image/gif but its content is image/png");
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", delimiter = '|', value = {
            "C:\\fakepath\\receipt.png | receipt.png",
            "../../etc/passwd.png      | passwd.png",
            "bad\0name\7.png           | badname.png",
            "'   '                     | upload",
            "null                      | upload",
            "folder/                   | upload"})
    void fileNameKeepsOnlyASafeBaseName(String original, String expected) {
        assertThat(ImageUpload.cleanName(original)).isEqualTo(expected);
    }

    @Test
    void veryLongFileNameIsCutToTheColumnSize() {
        assertThat(ImageUpload.cleanName("a".repeat(400) + ".png")).hasSize(255);
    }
}
