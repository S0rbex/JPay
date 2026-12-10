package ukma.jpay.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;

/**
 * Where staff land after logging in: administrators in the admin panel, operators in the payments log. Always
 * there, never on the page they tried to open before logging in, as before.
 */
public class RoleBasedLoginSuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    static final String ADMIN_HOME = "/admin";
    static final String OPERATOR_HOME = "/payments";

    /** {@code /admin} for administrators, {@code /payments} for everyone else on the staff. */
    public static String landingFor(Authentication authentication) {
        boolean admin = authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> Role.ROLE_ADMIN.name().equals(authority.getAuthority()));
        return admin ? ADMIN_HOME : OPERATOR_HOME;
    }

    @Override
    protected String determineTargetUrl(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) {
        return landingFor(authentication);
    }
}
