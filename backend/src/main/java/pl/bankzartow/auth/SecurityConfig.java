package pl.bankzartow.auth;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * Secures the application. The only authentication method is magic-link login
 * (decision D-ML5): password authentication was removed.
 *
 * <p>Access rules: the healthcheck and every static resource (the single-page
 * app shell and its assets) are public so the login screen can load; everything
 * under {@code /api/**} requires an authenticated session. Unauthenticated API
 * requests get a {@code 401} (via {@link HttpStatusEntryPoint}) rather than a
 * redirect, so the SPA can detect them and show the login screen itself.
 *
 * <p>CSRF is enabled for state-changing requests; the token is published in a
 * readable {@code XSRF-TOKEN} cookie and must be echoed in the
 * {@code X-XSRF-TOKEN} header, the standard single-page-app pattern.
 */
@Configuration
@ConditionalOnWebApplication(type = Type.SERVLET)
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        CsrfTokenRequestAttributeHandler csrfRequestHandler = new CsrfTokenRequestAttributeHandler();

        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers("/api/auth/session").permitAll()
                        // Magic-link request (T-021): public like login was, but still
                        // CSRF-protected; whether it is active is decided solely by
                        // MagicLinkGate (404 when closed). The confirm endpoint
                        // (T-022) is intentionally NOT opened here.
                        .requestMatchers(HttpMethod.POST, "/api/auth/magic-link").permitAll()
                        // Dev-only link preview (T-021): the handler exists solely in
                        // the dev profile; everywhere else this public path is a 404.
                        .requestMatchers(HttpMethod.GET, "/api/auth/magic-link/dev-preview").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        // Static resources and the single-page-app shell stay public so
                        // the login screen is reachable without a session.
                        .anyRequest().permitAll())
                .csrf(csrf -> csrf
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(csrfRequestHandler))
                .addFilterAfter(new CsrfCookieFilter(),
                        org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter.class)
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .logoutSuccessHandler((request, response, authentication) ->
                                response.setStatus(HttpStatus.NO_CONTENT.value()))
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID"))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)));

        return http.build();
    }
}
