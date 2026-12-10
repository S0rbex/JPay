package ukma.casino;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The casino's side of JPay's checkout API, written the way any merchant would write it: plain HTTP to JPay's
 * address, with the casino's secret key in the {@code Authorization} header. This is all the casino knows about
 * JPay.
 */
@Component
class JpayClient {

    private static final Logger log = LoggerFactory.getLogger(JpayClient.class);

    private final String publicUrl;
    private final boolean connected;
    private final RestClient http;

    JpayClient(@Value("${casino.jpay.url}") String url,
               @Value("${casino.jpay.public-url:}") String publicUrl,
               @Value("${casino.jpay.api-key:}") String apiKey) {
        String base = withoutTrailingSlash(url);
        this.publicUrl = publicUrl.isBlank() ? base : withoutTrailingSlash(publicUrl);
        this.connected = !apiKey.isBlank();
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder()
                .requestFactory(factory)
                .baseUrl(base)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey.strip())
                .build();
        log.info("The casino takes payments through JPay at {}{}", base,
                connected ? "" : ", but has no API key yet (set CASINO_JPAY_API_KEY)");
    }

    record OpenRequest(BigDecimal amount, String currency, String merchantReference, String description,
                       String returnUrl) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Session(UUID paymentId, String status, BigDecimal amount, String currency, String merchantReference,
                   String description, String url, String customerEmail, String card, String lastError,
                   Instant expiresAt) {
    }

    /** JPay said no, or couldn't be reached; {@code message} is safe to show on the casino's page. */
    static class JpayException extends RuntimeException {
        JpayException(String message, Throwable cause) {
            super(message, cause);
        }

        /** This key has no such payment, for example because the casino got another merchant's key since. */
        boolean isNotFound() {
            return getCause() instanceof HttpClientErrorException.NotFound;
        }
    }

    /** Whether the casino has an API key, so it can sell chips at all. */
    boolean connected() {
        return connected;
    }

    /** JPay's address as a browser opens it, for links to JPay's own pages. */
    String publicUrl() {
        return publicUrl;
    }

    /** Opens a checkout; the player pays at the returned session's {@code url}. */
    Session open(OpenRequest request) {
        return call(() -> http.post()
                .uri("/api/v1/checkout/sessions")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(Session.class));
    }

    /** How the payment stands now. The casino asks this instead of trusting the player's redirect. */
    Session get(UUID paymentId) {
        return call(() -> http.get()
                .uri("/api/v1/checkout/sessions/{id}", paymentId)
                .retrieve()
                .body(Session.class));
    }

    private static Session call(Supplier<Session> request) {
        try {
            return request.get();
        } catch (RestClientResponseException e) {
            String message = switch (e.getStatusCode().value()) {
                case 401 -> "JPay didn't accept the casino's API key.";
                case 403 -> "This API key can't open checkouts.";
                case 404 -> "JPay has no such payment for this casino.";
                case 422 -> "None of the casino's payment providers takes this currency.";
                default -> "JPay answered with an error (HTTP " + e.getStatusCode().value() + ").";
            };
            throw new JpayException(message, e);
        } catch (RestClientException e) {
            throw new JpayException("The casino couldn't reach JPay at the moment.", e);
        }
    }

    private static String withoutTrailingSlash(String url) {
        return url.strip().replaceAll("/+$", "");
    }
}
