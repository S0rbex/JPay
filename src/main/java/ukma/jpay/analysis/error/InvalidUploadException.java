package ukma.jpay.analysis.error;

import ukma.jpay.analysis.domain.ImageFormat;
import ukma.jpay.common.error.BusinessException;
import ukma.jpay.common.error.ProblemType;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class InvalidUploadException extends BusinessException {

    private static final List<String> ALLOWED_TYPES =
            Arrays.stream(ImageFormat.values()).map(ImageFormat::contentType).toList();

    private final Map<String, Object> properties;

    private InvalidUploadException(ProblemType type, String message, Map<String, Object> properties) {
        super(type, message);
        this.properties = properties;
    }

    public static InvalidUploadException empty() {
        return new InvalidUploadException(ProblemType.EMPTY_FILE, "Choose a non-empty image file", Map.of());
    }

    public static InvalidUploadException tooLarge(long sizeBytes, long maxBytes) {
        return new InvalidUploadException(ProblemType.FILE_TOO_LARGE,
                "The file has %d bytes; the limit is %d".formatted(sizeBytes, maxBytes),
                Map.of("maxBytes", maxBytes));
    }

    public static InvalidUploadException notAnImage() {
        return new InvalidUploadException(ProblemType.UNSUPPORTED_FILE_TYPE,
                "The file is not a JPEG, PNG, GIF or WebP image", Map.of("allowedTypes", ALLOWED_TYPES));
    }

    public static InvalidUploadException typeMismatch(String declared, ImageFormat actual) {
        return new InvalidUploadException(ProblemType.UNSUPPORTED_FILE_TYPE,
                "The file was sent as %s but its content is %s".formatted(declared, actual.contentType()),
                Map.of("allowedTypes", ALLOWED_TYPES));
    }

    @Override
    public Map<String, Object> properties() {
        return properties;
    }
}
