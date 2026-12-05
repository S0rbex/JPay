package ukma.jpay.security;

import java.security.Principal;
import java.util.UUID;

/**
 * A merchant's server calling the API with its secret key. It is not a person and has no password:
 * it can only open checkout sessions and read its own payments.
 */
public record MerchantPrincipal(UUID merchantId, String merchantName) implements Principal {

    public static final String ROLE = "ROLE_MERCHANT";

    /** Shown in the audit log as the actor, e.g. {@code merchant:Kyiv Coffee Roasters}. */
    @Override
    public String getName() {
        return "merchant:" + merchantName;
    }
}
