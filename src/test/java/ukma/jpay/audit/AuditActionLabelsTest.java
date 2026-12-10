package ukma.jpay.audit;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuditActionLabelsTest {

    @Test
    void knownActionsReadAsWhatSomeoneDid() {
        assertThat(AuditActionLabels.label("PAYMENT_REFUND")).isEqualTo("Refunded a payment");
        assertThat(AuditActionLabels.label("MERCHANT_API_KEY_ISSUE")).isEqualTo("Issued an API key");
        assertThat(AuditActionLabels.label("USER_SET_ENABLED")).isEqualTo("Enabled or disabled a user");
    }

    @Test
    void anUnknownActionKeepsItsCode() {
        assertThat(AuditActionLabels.label("SOMETHING_NEW")).isEqualTo("SOMETHING_NEW");
        assertThat(AuditActionLabels.label("PaymentServiceImpl.create")).isEqualTo("PaymentServiceImpl.create");
    }

    @Test
    void everyActionInTheCodeHasALabel() {
        assertThat(AuditActionLabels.all()).containsKeys(
                "CHECKOUT_OPEN", "CHECKOUT_PAY", "MERCHANT_CREATE", "MERCHANT_UPDATE", "MERCHANT_DELETE",
                "MERCHANT_API_KEY_ISSUE", "PAYMENT_CREATE", "PAYMENT_UPDATE_REFERENCE", "PAYMENT_DELETE",
                "PAYMENT_UPDATE_STATUS", "PAYMENT_RESOLVE", "PAYMENT_REFUND", "PROVIDER_CREATE", "PROVIDER_UPDATE",
                "PROVIDER_DELETE", "ATTEMPT_CREATE", "ATTEMPT_UPDATE_RESULT", "ATTEMPT_DELETE", "USER_CREATE",
                "USER_PASSWORD_RESET", "USER_SET_ENABLED", "USER_PASSWORD_CHANGE", "ADMIN_CREATE",
                "ADMIN_SET_PASSWORD");
    }
}
