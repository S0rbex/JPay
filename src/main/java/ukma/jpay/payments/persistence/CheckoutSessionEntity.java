package ukma.jpay.payments.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import ukma.jpay.payments.domain.CardSummary;

import org.hibernate.annotations.ColumnDefault;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The hosted checkout for one payment: its secret link, where to send the buyer back, and who paid with
 * which card. Only the card's brand, last four digits, expiry and holder name are stored.
 */
@Entity
@Table(name = "checkout_sessions")
public class CheckoutSessionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Version
    private Long version;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false, unique = true)
    private PaymentEntity payment;

    @NotNull
    @Column(nullable = false, unique = true, length = 64)
    private String token;

    @Size(max = 120)
    @Column(length = 120)
    private String description;

    @NotNull
    @Size(max = 2048)
    @Column(name = "return_url", nullable = false, length = 2048)
    private String returnUrl;

    @Size(max = 254)
    @Column(name = "customer_email", length = 254)
    private String customerEmail;

    @Size(max = 120)
    @Column(name = "cardholder_name", length = 120)
    private String cardholderName;

    @Size(max = 32)
    @Column(name = "card_brand", length = 32)
    private String cardBrand;

    @Size(max = 4)
    @Column(name = "card_last4", length = 4)
    private String cardLast4;

    @Column(name = "card_exp_month")
    private Integer cardExpMonth;

    @Column(name = "card_exp_year")
    private Integer cardExpYear;

    @Size(max = 200)
    @Column(name = "last_error", length = 200)
    private String lastError;

    /** The last error is the bank's refusal of the card, so another card may work. */
    @ColumnDefault("false")
    @Column(name = "card_declined", nullable = false)
    private boolean cardDeclined;

    @NotNull
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @NotNull
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected CheckoutSessionEntity() {
    }

    public CheckoutSessionEntity(PaymentEntity payment, String token, String description, String returnUrl,
                                 Instant createdAt, Instant expiresAt) {
        this.payment = Objects.requireNonNull(payment);
        this.token = Objects.requireNonNull(token);
        this.description = description;
        this.returnUrl = Objects.requireNonNull(returnUrl);
        this.createdAt = Objects.requireNonNull(createdAt);
        this.expiresAt = Objects.requireNonNull(expiresAt);
    }

    /** Remembers who is paying and with which card (summary only), replacing the previous try's card. */
    public void recordBuyer(String email, CardSummary card) {
        this.customerEmail = email;
        this.cardholderName = card.holderName();
        this.cardBrand = card.brand();
        this.cardLast4 = card.last4();
        this.cardExpMonth = card.expMonth();
        this.cardExpYear = card.expYear();
    }

    /** The bank refused the card; the buyer can try another one. */
    public void decline(String reason) {
        this.lastError = reason;
        this.cardDeclined = true;
    }

    /** The payment couldn't be tried, and the card isn't the reason. */
    public void fail(String reason) {
        this.lastError = reason;
        this.cardDeclined = false;
    }

    public void complete(Instant at) {
        this.lastError = null;
        this.cardDeclined = false;
        this.completedAt = at;
    }

    /** The last card used, or {@code null} before the buyer's first try. */
    public CardSummary getCard() {
        if (cardLast4 == null) {
            return null;
        }
        return new CardSummary(cardBrand, cardLast4, cardExpMonth, cardExpYear, cardholderName);
    }

    public UUID getId() {
        return id;
    }

    public PaymentEntity getPayment() {
        return payment;
    }

    public String getToken() {
        return token;
    }

    public String getDescription() {
        return description;
    }

    public String getReturnUrl() {
        return returnUrl;
    }

    public String getCustomerEmail() {
        return customerEmail;
    }

    public String getLastError() {
        return lastError;
    }

    public boolean isCardDeclined() {
        return cardDeclined;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}
