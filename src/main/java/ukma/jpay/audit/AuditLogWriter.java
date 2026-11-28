package ukma.jpay.audit;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists one audit record in its own transaction.
 *
 * <p>The audited business method runs inside its own {@code @Transactional} boundary. If the audit row were
 * saved in that same transaction, a failing operation would roll the row back together with the business data,
 * and the record of the failure would be lost. {@link Propagation#REQUIRES_NEW} suspends the business
 * transaction and commits the audit row on its own, so it survives regardless of the operation's outcome.
 *
 * <p>This is a separate bean on purpose: a call to {@code this.write(...)} from inside {@link AuditAspect}
 * would bypass the Spring proxy and {@code REQUIRES_NEW} would not take effect.
 */
@Component
class AuditLogWriter {

    private final AuditLogRepository repository;

    AuditLogWriter(AuditLogRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void write(AuditLogEntity entry) {
        repository.save(entry);
    }
}
