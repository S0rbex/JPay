package ukma.casino;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

import java.time.Duration;
import java.util.UUID;

/**
 * The cookie that says which player this browser is. The id is random and works like a session id: whoever has it
 * has the chips, so scripts can't read it and the casino never accepts an id it didn't issue.
 */
final class PlayerCookie {

    static final String NAME = "deepstack_player";
    private static final Duration MAX_AGE = Duration.ofDays(30);

    private PlayerCookie() {
    }

    /** The player id from the cookie, or {@code null} when it's missing or isn't an id. */
    static UUID parse(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException notAnId) {
            return null;
        }
    }

    static void write(UUID playerId, HttpServletRequest request, HttpServletResponse response) {
        // Lax, not Strict: the player comes back from JPay's page through a link on another site.
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(NAME, playerId.toString())
                .path(request.getContextPath().isEmpty() ? "/" : request.getContextPath())
                .maxAge(MAX_AGE)
                .httpOnly(true)
                .secure(request.isSecure())
                .sameSite("Lax")
                .build().toString());
    }
}
