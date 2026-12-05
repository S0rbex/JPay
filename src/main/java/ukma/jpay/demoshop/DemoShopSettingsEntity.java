package ukma.jpay.demoshop;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * The shop's connection to JPay: its secret API key, kept the way a real shop keeps it in its own
 * configuration. One row (id 1).
 */
@Entity
@Table(name = "demo_shop_settings")
class DemoShopSettingsEntity {

    static final short SINGLE_ROW = 1;

    @Id
    private Short id = SINGLE_ROW;

    @Column(name = "api_key", length = 128)
    private String apiKey;

    @Column(name = "updated_at")
    private Instant updatedAt;

    protected DemoShopSettingsEntity() {
    }

    static DemoShopSettingsEntity empty() {
        return new DemoShopSettingsEntity();
    }

    void connect(String apiKey, Instant at) {
        this.apiKey = apiKey;
        this.updatedAt = at;
    }

    String getApiKey() {
        return apiKey;
    }

    Instant getUpdatedAt() {
        return updatedAt;
    }
}
