package ukma.jpay.audit;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What each audited action means, as the admin panel's audit log says it: "Refunded a payment" rather than
 * {@code PAYMENT_REFUND}. An action without a label (a new one, or {@code ClassName.method}) shows its code.
 */
public final class AuditActionLabels {

    private static final Map<String, String> LABELS = labels();

    private AuditActionLabels() {
    }

    public static String label(String action) {
        return LABELS.getOrDefault(action, action);
    }

    /** Every known action → its label, grouped by what it changes. */
    public static Map<String, String> all() {
        return LABELS;
    }

    private static Map<String, String> labels() {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("PAYMENT_CREATE", "Created a payment");
        labels.put("PAYMENT_UPDATE_REFERENCE", "Changed an order number");
        labels.put("PAYMENT_UPDATE_STATUS", "Recorded a provider's answer");
        labels.put("PAYMENT_RESOLVE", "Resolved a stuck payment");
        labels.put("PAYMENT_REFUND", "Refunded a payment");
        labels.put("PAYMENT_DELETE", "Deleted a payment");
        labels.put("ATTEMPT_CREATE", "Added an attempt");
        labels.put("ATTEMPT_UPDATE_RESULT", "Changed an attempt");
        labels.put("ATTEMPT_DELETE", "Deleted an attempt");
        labels.put("CHECKOUT_OPEN", "Opened a checkout");
        labels.put("CHECKOUT_PAY", "Paid on the checkout page");
        labels.put("MERCHANT_CREATE", "Created a merchant");
        labels.put("MERCHANT_UPDATE", "Changed a merchant");
        labels.put("MERCHANT_DELETE", "Deleted a merchant");
        labels.put("MERCHANT_API_KEY_ISSUE", "Issued an API key");
        labels.put("PROVIDER_CREATE", "Added a provider");
        labels.put("PROVIDER_UPDATE", "Changed a provider");
        labels.put("PROVIDER_DELETE", "Deleted a provider");
        labels.put("USER_CREATE", "Created a user");
        labels.put("USER_PASSWORD_RESET", "Reset a password");
        labels.put("USER_SET_ENABLED", "Enabled or disabled a user");
        labels.put("USER_PASSWORD_CHANGE", "Changed their password");
        labels.put("ADMIN_CREATE", "Created an administrator");
        labels.put("ADMIN_SET_PASSWORD", "Set an administrator's password");
        return Collections.unmodifiableMap(labels);
    }
}
