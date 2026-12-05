package ukma.jpay.payments.domain;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;

class CardDetailsTest {

    @Test
    void numberIsKeptAsDigitsAndTheBrandComesFromIt() {
        CardDetails card = new CardDetails("4242 4242-4242 4242", 12, 2030, "123", " Olena ");
        assertThat(card.number()).isEqualTo("4242424242424242");
        assertThat(card.brand()).isEqualTo("Visa");
        assertThat(card.last4()).isEqualTo("4242");
        assertThat(card.holderName()).isEqualTo("Olena");
        assertThat(CardDetails.brandOf("5555555555554444")).isEqualTo("Mastercard");
        assertThat(CardDetails.brandOf("2221000000000009")).isEqualTo("Mastercard");
        assertThat(CardDetails.brandOf("378282246310005")).isEqualTo("American Express");
        assertThat(CardDetails.brandOf("6011111111111117")).isEqualTo("Card");
    }

    @Test
    void luhnChecksumCatchesTypos() {
        assertThat(CardDetails.isValidNumber("4242 4242 4242 4242")).isTrue();
        assertThat(CardDetails.isValidNumber("4242 4242 4242 4243")).isFalse();
        assertThat(CardDetails.isValidNumber("4242")).isFalse();
    }

    @Test
    void cardIsValidThroughItsExpiryMonth() {
        YearMonth now = YearMonth.of(2026, 12);
        assertThat(CardDetails.isExpired(12, 2026, now)).isFalse();
        assertThat(CardDetails.isExpired(11, 2026, now)).isTrue();
        assertThat(CardDetails.isExpired(1, 2027, now)).isFalse();
    }

    @Test
    void neitherTextNorJsonEverContainsTheFullNumberOrTheCode() {
        CardDetails card = new CardDetails("4242424242424242", 12, 2030, "987", "Olena");
        String json = JsonMapper.builder().build().writeValueAsString(card);

        assertThat(card.toString()).isEqualTo("Visa •••• 4242");
        assertThat(json).isEqualTo("\"Visa •••• 4242\"");
        assertThat(card + json).doesNotContain("4242424242424242").doesNotContain("987");
    }
}
