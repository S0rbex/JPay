package ukma.jpay.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Authenticates a merchant's server by its secret key: {@code Authorization: Bearer jpay_sk_…}.
 * Runs before the JWT filter; any other bearer value is left for the JWT filter.
 * An unknown key leaves the request anonymous, so the API answers 401.
 */
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final ApiKeyAuthenticator authenticator;

    public ApiKeyAuthenticationFilter(ApiKeyAuthenticator authenticator) {
        this.authenticator = authenticator;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith(BEARER_PREFIX + ApiKeyAuthenticator.PREFIX)
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            String key = header.substring(BEARER_PREFIX.length()).trim();
            authenticator.authenticate(key).ifPresent(merchant -> {
                var authentication = new UsernamePasswordAuthenticationToken(
                        merchant, null, List.of(new SimpleGrantedAuthority(MerchantPrincipal.ROLE)));
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authentication);
            });
        }
        filterChain.doFilter(request, response);
    }
}
