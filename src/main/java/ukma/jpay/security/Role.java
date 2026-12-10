package ukma.jpay.security;

/**
 * Staff roles. They form a hierarchy (see {@code SecurityConfig.roleHierarchy}): ADMIN can do everything an
 * OPERATOR can.
 */
public enum Role {

    ROLE_ADMIN("Administrator", "Sets up merchants, providers and users; refunds and corrects payment history"),
    ROLE_OPERATOR("Operator", "Watches payments, resolves stuck ones and checks payment documents");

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
