package ukma.jpay.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final CustomAuthenticationEntryPoint authenticationEntryPoint;
    private final CustomAccessDeniedHandler accessDeniedHandler;

    public SecurityConfig(CustomAuthenticationEntryPoint authenticationEntryPoint,
                          CustomAccessDeniedHandler accessDeniedHandler) {
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
    }

    @Bean
    public JwtAuthenticationFilter jwtAuthenticationFilter(JwtService jwtService,
                                                           UserDetailsService userDetailsService) {
        return new JwtAuthenticationFilter(jwtService, userDetailsService);
    }

    /**
     * Merchant servers authenticate with their secret key. Created here (not as a component) so web slice tests
     * that don't load the payments module don't need an {@link ApiKeyAuthenticator}.
     */
    @Bean
    public ApiKeyAuthenticationFilter apiKeyAuthenticationFilter(ApiKeyAuthenticator apiKeyAuthenticator) {
        return new ApiKeyAuthenticationFilter(apiKeyAuthenticator);
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * ADMIN includes everything an OPERATOR may do. Both the URL rules below and {@code @PreAuthorize} use it.
     */
    @Bean
    static RoleHierarchy roleHierarchy() {
        return RoleHierarchyImpl.withDefaultRolePrefix()
                .role("ADMIN").implies("OPERATOR")
                .build();
    }

    /**
     * Tracks web sessions so that disabling a user or resetting their password signs them out everywhere.
     */
    @Bean
    public SessionRegistry sessionRegistry() {
        return new SessionRegistryImpl();
    }

    @Bean
    public HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    /**
     * CORS for the token-based API only. Spring Security applies this bean to every filter chain, so it is
     * registered for {@code /api/**} alone: the session-based pages must not be readable cross-origin.
     * The API authenticates with a bearer header, not cookies, so credentialed CORS is not needed.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(List.of("*"));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setExposedHeaders(List.of("Location"));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

    @Bean
    @Order(0)
    public SecurityFilterChain actuatorSecurityFilterChain(HttpSecurity http,
                                                           JwtAuthenticationFilter jwtAuthenticationFilter) throws Exception {
        http
                .securityMatcher(EndpointRequest.toAnyEndpoint())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(EndpointRequest.to("health", "info")).permitAll()
                        .anyRequest().hasRole("ADMIN")
                )
                .httpBasic(basic -> basic.authenticationEntryPoint(authenticationEntryPoint))
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    @Order(1)
    public SecurityFilterChain apiSecurityFilterChain(HttpSecurity http,
                                                      JwtAuthenticationFilter jwtAuthenticationFilter,
                                                      ApiKeyAuthenticationFilter apiKeyAuthenticationFilter)
            throws Exception {
        http
                .securityMatcher("/api/**")
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                )
                // Who may do what in the API. Write rules that are not listed fall through to ADMIN, so a new
                // endpoint is admin-only until someone decides otherwise.
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/v1/auth/**").permitAll()
                        // Merchant servers (secret API key) open checkout sessions and read their own payments.
                        // They are not staff, so the staff rules below never match them.
                        .requestMatchers("/api/v1/checkout/**").hasRole("MERCHANT")
                        // All staff can read.
                        .requestMatchers(HttpMethod.GET, "/api/**").hasRole("OPERATOR")
                        // Operators resolve payments stuck at a provider, as on the payment page.
                        .requestMatchers(HttpMethod.POST, "/api/v1/payments/*/resolution").hasRole("OPERATOR")
                        // Operators upload payment documents for AI analysis; reading the history is a GET above.
                        .requestMatchers(HttpMethod.POST, "/api/v1/analyses").hasRole("OPERATOR")
                        // Everything else is for administrators: merchants, providers, provider webhooks, and
                        // creating or correcting payments and attempts by hand. Payments normally come from
                        // merchants through checkout, and attempts are JPay's record of what providers answered.
                        .anyRequest().hasRole("ADMIN")
                )
                .addFilterBefore(apiKeyAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain webSecurityFilterChain(HttpSecurity http,
                                                      SessionRegistry sessionRegistry) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/css/**", "/img/**", "/fonts/**", "/js/**", "/error").permitAll()
                        // With any query: formLogin().permitAll() opens only the exact /login, so ?error, ?expired and
                        // ?passwordChanged would be redirected to a login page without the message.
                        .requestMatchers("/login").permitAll()
                        // Buyers: the hosted checkout page is reached by its secret link, without an account.
                        .requestMatchers("/pay/**").permitAll()
                        // Reachable without a session: someone with a temporary password cannot sign in yet.
                        .requestMatchers("/password/change").permitAll()
                        // The admin panel: every page and form under /admin. Its controllers check again.
                        .requestMatchers("/admin", "/admin/**").hasRole("ADMIN")
                        .requestMatchers("/merchants/new").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/merchants").hasRole("ADMIN")
                        // Payments come from buyers on the checkout page. Any staff member resolves one stuck at
                        // its provider (/payments/*/resolve); refunds are for administrators.
                        .requestMatchers(HttpMethod.POST, "/payments/*/refund").hasRole("ADMIN")
                        .requestMatchers("/merchants/*/api-key").hasRole("ADMIN")
                        .requestMatchers("/users", "/users/**").hasRole("ADMIN")
                        .anyRequest().authenticated()
                )
                .formLogin(form -> form
                        .loginPage("/login")
                        // Administrators land in the admin panel, operators in the payments log.
                        .successHandler(new RoleBasedLoginSuccessHandler())
                        .failureHandler(SecurityConfig::onLoginFailure)
                        .permitAll()
                )
                .sessionManagement(session -> session
                        .sessionConcurrency(concurrency -> concurrency
                                .maximumSessions(-1)
                                .sessionRegistry(sessionRegistry)
                                .expiredUrl("/login?expired"))
                )
                .logout(logout -> logout
                        .logoutSuccessUrl("/login?logout")
                        .permitAll()
                );

        return http.build();
    }

    /**
     * A correct but temporary password leads to the page where the user sets a new one. Every other failure,
     * including a disabled account, gets the same generic message.
     */
    private static void onLoginFailure(HttpServletRequest request, HttpServletResponse response,
                                       AuthenticationException exception) throws IOException {
        if (exception instanceof CredentialsExpiredException) {
            String username = Objects.requireNonNullElse(request.getParameter("username"), "");
            response.sendRedirect(request.getContextPath() + "/password/change?expired&username="
                    + URLEncoder.encode(username, StandardCharsets.UTF_8));
            return;
        }
        response.sendRedirect(request.getContextPath() + "/login?error");
    }
}
