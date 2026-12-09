package ukma.jpay.demoshop;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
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

/**
 * The shop's side of the JPay checkout API, written the way a merchant would write it: plain HTTP with the
 * secret key in the {@code Authorization} header.
 */
@Component
class JpayCheckoutClient {

    private final Environment environment;
    private final String configuredBaseUrl;
    private final RestClient http;

    JpayCheckoutClient(Environment environment, @Value("${jpay.demo-shop.api-base-url:}") String configuredBaseUrl) {
        this.environment = environment;
        this.configuredBaseUrl = configuredBaseUrl;
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    record OpenRequest(BigDecimal amount, String currency, String merchantReference, String description,
                       String returnUrl) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Session(UUID paymentId, String status, BigDecimal amount, String currency, String merchantReference,
                   String description, String url, String customerEmail, String card, String lastError,
                   Instant expiresAt) {
    }

    /** JPay said no, or couldn't be reached; {@code message} is safe to show on the shop's page. */
    static class JpayException extends RuntimeException {
        JpayException(String message, Throwable cause) {
            super(message, cause);
        }

        /** This key has no such payment, for example because the shop was connected to another merchant since. */
        boolean isNotFound() {
            return getCause() instanceof HttpClientErrorException.NotFound;
        }
    }

    Session open(String apiKey, OpenRequest request) {
        return call(() -> http.post()
                .uri(baseUrl() + "/api/v1/checkout/sessions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(Session.class));
    }

    Session get(String apiKey, UUID paymentId) {
        return call(() -> http.get()
                .uri(baseUrl() + "/api/v1/checkout/sessions/{id}", paymentId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .retrieve()
                .body(Session.class));
    }

    /** Where JPay's API is: the configured address, or this same server when the shop runs inside JPay. */
    String baseUrl() {
        if (!configuredBaseUrl.isBlank()) {
            return configuredBaseUrl.replaceAll("/+$", "");
        }
        return "http://localhost:" + environment.getProperty("local.server.port", "8080");
    }

    private static Session call(java.util.function.Supplier<Session> request) {
        try {
            return request.get();
        } catch (RestClientResponseException e) {
            String message = switch (e.getStatusCode().value()) {
                case 401 -> "JPay didn't accept the shop's API key. An administrator can connect the shop again.";
                case 403 -> "This API key can't open checkouts.";
                case 404 -> "JPay has no such payment for this shop.";
                case 422 -> "None of the shop's payment providers takes this currency.";
                default -> "JPay answered with an error (HTTP " + e.getStatusCode().value() + ").";
            };
            throw new JpayException(message, e);
        } catch (RestClientException e) {
            throw new JpayException("The shop couldn't reach JPay at the moment.", e);
        }
    }
}
