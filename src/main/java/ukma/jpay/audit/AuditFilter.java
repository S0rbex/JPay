package ukma.jpay.audit;

/**
 * Which audit records to show. Blank values mean "any".
 *
 * @param action     one action code, e.g. {@code PAYMENT_REFUND}
 * @param username   who did it
 * @param failedOnly only calls that failed
 */
public record AuditFilter(String action, String username, boolean failedOnly) {

    public AuditFilter {
        action = blankToNull(action);
        username = blankToNull(username);
    }

    public static AuditFilter none() {
        return new AuditFilter(null, null, false);
    }

    public boolean isEmpty() {
        return action == null && username == null && !failedOnly;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
