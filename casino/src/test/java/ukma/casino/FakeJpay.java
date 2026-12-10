package ukma.casino;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * A stand-in for JPay's checkout API on a free local port, so the casino's tests run without JPay. It answers
 * like JPay does and lets a test decide how each payment ends ({@link #set}).
 */
final class FakeJpay implements AutoCloseable {

    static final String API_KEY = "jpay_sk_onlyForTheCasinoTests_000000000000";
    static final String PAY_PAGE = "http://jpay.test/pay/";

    private final HttpServer server;
    private final Map<UUID, Payment> payments = new ConcurrentHashMap<>();
    /** The JSON bodies the casino sent to open checkouts, oldest first. */
    final List<String> opened = new CopyOnWriteArrayList<>();

    private record Payment(String status, String lastError) {
    }

    private FakeJpay() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api/v1/checkout/sessions", this::answer);
        server.start();
    }

    static FakeJpay start() {
        try {
            return new FakeJpay();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** The payment's status from now on, as JPay would report it. */
    void set(UUID paymentId, String status, String lastError) {
        payments.put(paymentId, new Payment(status, lastError));
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void answer(HttpExchange exchange) throws IOException {
        try (exchange) {
            if (!("Bearer " + API_KEY).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                send(exchange, 401, "{}");
                return;
            }
            String path = exchange.getRequestURI().getPath();
            if ("POST".equals(exchange.getRequestMethod())) {
                opened.add(new String(exchange.getRequestBody().readAllBytes(), UTF_8));
                UUID paymentId = UUID.randomUUID();
                set(paymentId, "INITIATED", null);
                send(exchange, 201, session(paymentId));
                return;
            }
            UUID paymentId = UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
            if (!payments.containsKey(paymentId)) {
                send(exchange, 404, "{}");
                return;
            }
            send(exchange, 200, session(paymentId));
        }
    }

    private String session(UUID paymentId) {
        Payment payment = payments.get(paymentId);
        boolean paid = payment.status().equals("SUCCEEDED") || payment.status().equals("REFUNDED");
        return """
                {"paymentId":"%s","status":"%s","amount":20.00,"currency":"USD","url":"%s",\
                "card":%s,"lastError":%s,"expiresAt":"%s"}"""
                .formatted(paymentId, payment.status(), PAY_PAGE + "cs_" + paymentId,
                        paid ? "\"Visa •••• 4242\"" : null,
                        payment.lastError() == null ? null : "\"" + payment.lastError() + "\"",
                        Instant.now().plusSeconds(3600));
    }

    private static void send(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
    }
}
