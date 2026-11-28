package ukma.jpay.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One call of a method marked with {@link AuditAction}.
 */
@Entity
@Table(name = "audit_log", indexes = {
        @Index(name = "idx_audit_log_occurred_at", columnList = "occurred_at"),
        @Index(name = "idx_audit_log_action", columnList = "action")
})
public class AuditLogEntity {

    static final int MAX_TEXT_LENGTH = 4000;
    static final int MAX_MESSAGE_LENGTH = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "duration_ms", nullable = false)
    private long durationMs;

    @Column(nullable = false, length = 100)
    private String username;

    @Column(nullable = false, length = 100)
    private String action;

    @Column(name = "method_name", nullable = false, length = 255)
    private String methodName;

    @Column(length = MAX_TEXT_LENGTH)
    private String arguments;

    @Column(length = MAX_TEXT_LENGTH)
    private String result;

    @Column(name = "exception_thrown", nullable = false)
    private boolean exceptionThrown;

    @Column(name = "exception_type", length = 255)
    private String exceptionType;

    @Column(name = "exception_message", length = MAX_MESSAGE_LENGTH)
    private String exceptionMessage;

    protected AuditLogEntity() {
    }

    private AuditLogEntity(Instant occurredAt, long durationMs, String username, String action,
                           String methodName, String arguments) {
        this.occurredAt = occurredAt;
        this.durationMs = durationMs;
        this.username = username;
        this.action = action;
        this.methodName = methodName;
        this.arguments = truncate(arguments, MAX_TEXT_LENGTH);
    }

    static AuditLogEntity success(Instant occurredAt, long durationMs, String username, String action,
                                  String methodName, String arguments, String result) {
        var entry = new AuditLogEntity(occurredAt, durationMs, username, action, methodName, arguments);
        entry.result = truncate(result, MAX_TEXT_LENGTH);
        return entry;
    }

    static AuditLogEntity failure(Instant occurredAt, long durationMs, String username, String action,
                                  String methodName, String arguments, Throwable exception) {
        var entry = new AuditLogEntity(occurredAt, durationMs, username, action, methodName, arguments);
        entry.exceptionThrown = true;
        entry.exceptionType = exception.getClass().getName();
        entry.exceptionMessage = truncate(exception.getMessage(), MAX_MESSAGE_LENGTH);
        return entry;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength - 3) + "...";
    }

    public Long getId() {
        return id;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public String getUsername() {
        return username;
    }

    public String getAction() {
        return action;
    }

    public String getMethodName() {
        return methodName;
    }

    public String getArguments() {
        return arguments;
    }

    public String getResult() {
        return result;
    }

    public boolean isExceptionThrown() {
        return exceptionThrown;
    }

    public String getExceptionType() {
        return exceptionType;
    }

    public String getExceptionMessage() {
        return exceptionMessage;
    }
}
