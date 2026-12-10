package ukma.casino;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Refuses a form or script on another website that posts to the casino, for example to open checkouts at JPay in
 * the casino's name. Browsers say where a request comes from in {@code Sec-Fetch-Site}. The casino has no logins,
 * so this one header check does the job of JPay's CSRF tokens.
 */
@Component
class CrossSiteGuard extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if ("POST".equals(request.getMethod()) && "cross-site".equals(request.getHeader("Sec-Fetch-Site"))) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "Requests from other websites aren't accepted.");
            return;
        }
        chain.doFilter(request, response);
    }
}
