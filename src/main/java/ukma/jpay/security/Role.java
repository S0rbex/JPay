package ukma.jpay.security;

/**
 * Staff roles. They form a hierarchy (see {@code SecurityConfig.roleHierarchy}): every role also has the rights of
 * the roles below it, so ADMIN can do everything an OPERATOR can, and an OPERATOR everything a VIEWER can.
 */
public enum Role {

    ROLE_ADMIN("Administrator", "Manages users, merchants and providers; corrects payment history"),
    ROLE_OPERATOR("Operator", "Creates payments and records payment attempts"),
    ROLE_VIEWER("Viewer", "Read-only access to merchants, providers and payments");

    private final String label;
    private final String description;

    Role(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }
}
