package ukma.jpay.analysis.web;

import ukma.jpay.analysis.domain.AnalysisStatus;
import ukma.jpay.analysis.domain.ImageAnalysis;
import ukma.jpay.analysis.domain.PaymentDocumentAnalysis;

import java.time.Instant;
import java.util.UUID;

public record AnalysisResponse(
        UUID id,
        String fileName,
        String contentType,
        long sizeBytes,
        AnalysisStatus status,
        PaymentDocumentAnalysis result,
        String model,
        String error,
        long processingTimeMs,
        Instant createdAt,
        String uploadedBy) {

    static AnalysisResponse from(ImageAnalysis analysis) {
        return new AnalysisResponse(analysis.id(), analysis.fileName(), analysis.contentType(), analysis.sizeBytes(),
                analysis.status(), analysis.result(), analysis.model(), analysis.errorMessage(),
                analysis.processingTimeMs(), analysis.createdAt(), analysis.uploadedBy());
    }
}
