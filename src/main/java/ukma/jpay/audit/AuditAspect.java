package ukma.jpay.audit;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Writes one {@link AuditLogEntity} for every call of a method marked with {@link AuditAction}.
 *
 * <p>{@link Ordered#HIGHEST_PRECEDENCE} puts this advice outside the {@code @Transactional} advice of the
 * audited services. The service's transaction therefore opens and commits inside {@link #audit}'s call to
 * {@code joinPoint.proceed()}, so a commit-time failure (for example a deferred bean validation) surfaces as a
 * thrown exception that this aspect can see and record. Combined with {@link AuditLogWriter}'s
 * {@code REQUIRES_NEW}, the audit row is committed on its own and is never rolled back with the business data.
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class AuditAspect {

    static final String ANONYMOUS = "anonymous";

    private static final Logger log = LoggerFactory.getLogger(AuditAspect.class);

    private final AuditLogWriter writer;
    private final JsonMapper jsonMapper;

    AuditAspect(AuditLogWriter writer, JsonMapper jsonMapper) {
        this.writer = writer;
        this.jsonMapper = jsonMapper;
    }

    @Around("@annotation(ukma.jpay.audit.AuditAction)")
    public Object audit(ProceedingJoinPoint joinPoint) throws Throwable {
        Instant occurredAt = Instant.now();
        long startedNanos = System.nanoTime();

        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        // Read the annotation from the signature rather than binding it as an advice parameter: an inline
        // @annotation(x) binding combined with HIGHEST_PRECEDENCE ordering fails to bind under CGLIB proxies.
        AuditAction auditAction = signature.getMethod().getAnnotation(AuditAction.class);
        String methodName = signature.getDeclaringType().getSimpleName() + "." + signature.getName();
        String action = auditAction.value().isBlank() ? methodName : auditAction.value();
        String username = currentUsername();
        String arguments = auditAction.recordArguments()
                ? describeArguments(signature.getParameterNames(), joinPoint.getArgs())
                : null;

        try {
            Object result = joinPoint.proceed();
            String recordedResult = auditAction.recordResult() && result != null ? toJson(result) : null;
            save(AuditLogEntity.success(occurredAt, elapsedMillis(startedNanos), username, action,
                    methodName, arguments, recordedResult), action);
            return result;
        } catch (Throwable exception) {
            // The audit row is written in its own transaction (AuditLogWriter.REQUIRES_NEW), so it survives the
            // rollback of the failed business operation. A failure to write the audit row must never replace the
            // original exception: it is attached as suppressed and the original is rethrown unchanged.
            try {
                writer.write(AuditLogEntity.failure(occurredAt, elapsedMillis(startedNanos), username, action,
                        methodName, arguments, exception));
            } catch (RuntimeException auditFailure) {
                exception.addSuppressed(auditFailure);
                log.warn("Could not write audit record for failed action {}", action, auditFailure);
            }
            throw exception;
        }
    }

    private void save(AuditLogEntity entry, String action) {
        try {
            writer.write(entry);
        } catch (RuntimeException auditFailure) {
            // The operation itself succeeded; losing its audit row must not fail the call. Log and move on.
            log.warn("Could not write audit record for action {}", action, auditFailure);
        }
    }

    private static String currentUsername() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return ANONYMOUS;
        }
        return authentication.getName();
    }

    private String describeArguments(String[] names, Object[] values) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i++) {
            String name = names != null && i < names.length ? names[i] : "arg" + i;
            arguments.put(name, values[i]);
        }
        return toJson(arguments);
    }

    private String toJson(Object value) {
        try {
            return jsonMapper.writeValueAsString(value);
        } catch (JacksonException e) {
            return String.valueOf(value);
        }
    }

    private static long elapsedMillis(long startedNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
    }
}
