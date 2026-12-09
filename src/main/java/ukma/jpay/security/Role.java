package ukma.jpay.security;

/**
 * Staff roles. They form a hierarchy (see {@code SecurityConfig.roleHierarchy}): ADMIN can do everything an
 * OPERATOR can.
 */
public enum Role {

    ROLE_ADMIN("Administrator", "Manages users, merchants and providers; corrects payment history"),
    ROLE_OPERATOR("Operator", "Reads merchants, providers and payments; creates payments through the API");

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
