package ukma.jpay.demoshop;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/** Reads and changes the shop's JPay API key. */
@Service
class DemoShopSettings {

    private final DemoShopSettingsRepository repository;

    DemoShopSettings(DemoShopSettingsRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    Optional<String> apiKey() {
        return repository.findById(DemoShopSettingsEntity.SINGLE_ROW)
                .map(DemoShopSettingsEntity::getApiKey)
                .filter(key -> !key.isBlank());
    }

    @Transactional
    void connect(String apiKey) {
        var settings = repository.findById(DemoShopSettingsEntity.SINGLE_ROW).orElseGet(DemoShopSettingsEntity::empty);
        settings.connect(apiKey.trim(), Instant.now());
        repository.save(settings);
    }

    /** "jpay_sk_Ab3x…", so the settings page can show which key is in use without showing it. */
    static String hint(String apiKey) {
        return apiKey.length() <= 12 ? "…" : apiKey.substring(0, 12) + "…";
    }
}
