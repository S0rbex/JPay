package ukma.jpay.analysis.service;

import ukma.jpay.analysis.domain.ImageFormat;
import ukma.jpay.analysis.error.InvalidUploadException;
import ukma.jpay.analysis.persistence.ImageAnalysisEntity;

import java.util.Locale;

/**
 * An uploaded file that passed validation: not empty, within the size limit, and really an image of a supported
 * format (recognised by its content, see {@link ImageFormat#detect}).
 */
public record ImageUpload(String fileName, ImageFormat format, byte[] bytes) {

    private static final String DEFAULT_NAME = "upload";
    private static final String GENERIC_TYPE = "application/octet-stream";

    /**
     * @param originalName  the name the client sent (may carry a path, may be missing)
     * @param declaredType  the part's Content-Type; a specific type must match the content, a missing or generic
     *                      one is ignored
     * @param bytes         the file content
     * @param maxBytes      the size limit
     */
    public static ImageUpload of(String originalName, String declaredType, byte[] bytes, long maxBytes) {
        if (bytes == null || bytes.length == 0) {
            throw InvalidUploadException.empty();
        }
        if (bytes.length > maxBytes) {
            throw InvalidUploadException.tooLarge(bytes.length, maxBytes);
        }
        ImageFormat format = ImageFormat.detect(bytes).orElseThrow(InvalidUploadException::notAnImage);
        String declared = normalizeType(declaredType);
        if (declared != null && !declared.equals(format.contentType())) {
            throw InvalidUploadException.typeMismatch(declared, format);
        }
        return new ImageUpload(cleanName(originalName), format, bytes);
    }

    public long size() {
        return bytes.length;
    }

    /**
     * Keeps only the base name (browsers may send "C:\fakepath\receipt.png"), drops control characters and fits
     * the column.
     */
    static String cleanName(String originalName) {
        if (originalName == null) {
            return DEFAULT_NAME;
        }
        String base = originalName.substring(Math.max(originalName.lastIndexOf('/'), originalName.lastIndexOf('\\')) + 1);
        String clean = base.replaceAll("\\p{Cntrl}", "").strip();
        if (clean.isEmpty()) {
            return DEFAULT_NAME;
        }
        return clean.length() <= ImageAnalysisEntity.MAX_FILE_NAME_LENGTH
                ? clean
                : clean.substring(0, ImageAnalysisEntity.MAX_FILE_NAME_LENGTH);
    }

    private static String normalizeType(String declaredType) {
        if (declaredType == null || declaredType.isBlank()) {
            return null;
        }
        String type = declaredType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        if (type.equals(GENERIC_TYPE)) {
            return null;
        }
        return type.equals("image/jpg") ? "image/jpeg" : type;
    }
}
