package ukma.jpay.audit;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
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
 */
@Aspect
@Component
class AuditAspect {

    static final String ANONYMOUS = "anonymous";

    private final AuditLogRepository repository;
    private final JsonMapper jsonMapper;

    AuditAspect(AuditLogRepository repository, JsonMapper jsonMapper) {
        this.repository = repository;
        this.jsonMapper = jsonMapper;
    }

    @Around("@annotation(auditAction)")
    public Object audit(ProceedingJoinPoint joinPoint, AuditAction auditAction) throws Throwable {
        Instant occurredAt = Instant.now();
        long startedNanos = System.nanoTime();

        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        String methodName = signature.getDeclaringType().getSimpleName() + "." + signature.getName();
        String action = auditAction.value().isBlank() ? methodName : auditAction.value();
        String username = currentUsername();
        String arguments = describeArguments(signature.getParameterNames(), joinPoint.getArgs());

        try {
            Object result = joinPoint.proceed();
            repository.save(AuditLogEntity.success(occurredAt, elapsedMillis(startedNanos), username, action,
                    methodName, arguments, result == null ? null : toJson(result)));
            return result;
        } catch (Throwable exception) {
            // Part 2 of the assignment (docs/AUDIT_HANDOFF.md): this record must survive the rollback of
            // the business transaction, and a failure to save it must never replace `exception`.
            repository.save(AuditLogEntity.failure(occurredAt, elapsedMillis(startedNanos), username, action,
                    methodName, arguments, exception));
            throw exception;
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
