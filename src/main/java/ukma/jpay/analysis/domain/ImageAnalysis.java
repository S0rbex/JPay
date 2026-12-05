package ukma.jpay.analysis.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * One entry of the analysis history.
 *
 * @param status           whether {@code result} came from the model or is the fallback
 * @param model            the model the analysis was sent to
 * @param errorMessage     why the fallback was used; {@code null} when the model answered
 * @param processingTimeMs time from sending the image to having the result, model call included
 * @param createdAt        when the upload was received
 */
public record ImageAnalysis(
        UUID id,
        String fileName,
        String contentType,
        long sizeBytes,
        AnalysisStatus status,
        PaymentDocumentAnalysis result,
        String model,
        String errorMessage,
        long processingTimeMs,
        Instant createdAt,
        String uploadedBy) {
}
