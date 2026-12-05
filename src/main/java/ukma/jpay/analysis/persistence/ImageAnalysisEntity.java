package ukma.jpay.analysis.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import org.hibernate.annotations.ColumnTransformer;
import ukma.jpay.analysis.domain.AnalysisStatus;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One analysed upload: which file, what the model found (or the fallback), how long it took. The image itself is
 * not stored: the history keeps only metadata and the structured result.
 */
@Entity
@Table(name = "image_analyses", indexes = {
        @Index(name = "idx_image_analyses_created_at", columnList = "created_at"),
        @Index(name = "idx_image_analyses_status", columnList = "status")
})
public class ImageAnalysisEntity {

    public static final int MAX_FILE_NAME_LENGTH = 255;
    public static final int MAX_ERROR_LENGTH = 500;

    @Id
    private UUID id;

    @Column(name = "file_name", nullable = false, length = MAX_FILE_NAME_LENGTH)
    private String fileName;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AnalysisStatus status;

    /** {@code PaymentDocumentAnalysis} as JSON; jsonb so it can be queried in SQL (result->>'merchantName'). */
    @ColumnTransformer(write = "?::jsonb")
    @Column(nullable = false, columnDefinition = "jsonb")
    private String result;

    @Column(nullable = false, length = 64)
    private String model;

    @Column(name = "error_message", length = MAX_ERROR_LENGTH)
    private String errorMessage;

    @Column(name = "processing_time_ms", nullable = false)
    private long processingTimeMs;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "uploaded_by", nullable = false, length = 100)
    private String uploadedBy;

    protected ImageAnalysisEntity() {
    }

    public ImageAnalysisEntity(String fileName, String contentType, long sizeBytes, AnalysisStatus status,
                               String result, String model, String errorMessage, long processingTimeMs,
                               Instant createdAt, String uploadedBy) {
        this.id = UUID.randomUUID();
        this.fileName = Objects.requireNonNull(fileName);
        this.contentType = Objects.requireNonNull(contentType);
        this.sizeBytes = sizeBytes;
        this.status = Objects.requireNonNull(status);
        this.result = Objects.requireNonNull(result);
        this.model = Objects.requireNonNull(model);
        this.errorMessage = errorMessage;
        this.processingTimeMs = processingTimeMs;
        this.createdAt = Objects.requireNonNull(createdAt);
        this.uploadedBy = Objects.requireNonNull(uploadedBy);
    }

    public UUID getId() {
        return id;
    }

    public String getFileName() {
        return fileName;
    }

    public String getContentType() {
        return contentType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public AnalysisStatus getStatus() {
        return status;
    }

    public String getResult() {
        return result;
    }

    public String getModel() {
        return model;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public long getProcessingTimeMs() {
        return processingTimeMs;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getUploadedBy() {
        return uploadedBy;
    }
}
