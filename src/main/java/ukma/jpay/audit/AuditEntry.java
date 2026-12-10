package ukma.jpay.audit;

import java.time.Instant;

/**
 * One audit record as the admin panel shows it.
 *
 * @param label     what the action means, e.g. "Refunded a payment" ({@link AuditActionLabels})
 * @param arguments what the call was given, as recorded (secrets are never recorded), or null
 * @param result    what it returned, as recorded, or null
 * @param failed    whether it threw instead of returning
 * @param failure   the exception's message when it failed, or null
 */
public record AuditEntry(long id, Instant occurredAt, String username, String action, String label,
                         String arguments, String result, boolean failed, String failure) {

    static AuditEntry of(AuditLogEntity entity) {
        return new AuditEntry(entity.getId(), entity.getOccurredAt(), entity.getUsername(), entity.getAction(),
                AuditActionLabels.label(entity.getAction()), entity.getArguments(), entity.getResult(),
                entity.isExceptionThrown(), entity.getExceptionMessage());
    }
}
