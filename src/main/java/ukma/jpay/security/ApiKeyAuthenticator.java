package ukma.jpay.security;

import java.util.Optional;

/**
 * Checks a merchant's secret API key ({@code jpay_sk_…}). Implemented by the payments module, which owns
 * merchants and their keys, so security does not depend on payments.
 */
public interface ApiKeyAuthenticator {

    /** Every merchant key starts with this, which is how the filter tells it apart from a JWT. */
    String PREFIX = "jpay_sk_";

    /** The merchant the key belongs to, or empty when the key is unknown or was replaced. */
    Optional<MerchantPrincipal> authenticate(String rawKey);
}
