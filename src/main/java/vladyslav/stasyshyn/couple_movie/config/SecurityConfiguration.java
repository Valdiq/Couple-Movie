package vladyslav.stasyshyn.couple_movie.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import vladyslav.stasyshyn.couple_movie.model.Role;
import vladyslav.stasyshyn.couple_movie.ratelimit.RateLimitFilter;
import vladyslav.stasyshyn.couple_movie.ratelimit.RateLimitProperties;
import vladyslav.stasyshyn.couple_movie.ratelimit.RateLimiter;

import java.io.IOException;
import java.util.List;

@Configuration
@Slf4j
@EnableWebSecurity
@RequiredArgsConstructor
@EnableMethodSecurity
@EnableConfigurationProperties(RateLimitProperties.class)
public class SecurityConfiguration {

    private final JwtAuthenticationFilter jwtAuthFilter;
    private final AuthenticationProvider authenticationProvider;
    private final OAuth2LoginSuccessHandler oAuth2LoginSuccessHandler;
    private final ClientRegistrationRepository clientRegistrationRepository;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties rateLimitProperties;

    @Value("${app.frontend.url}")
    private String frontendUrl;

    @Value("${app.frontend.previous-url:}")
    private String previousFrontendUrl;

    @Value("${app.loadtest.seed-enabled:false}")
    private boolean loadTestSeedEnabled;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth
                        // IMP-16: the async dispatch that finishes a streamed AI chat answer was authorised when
                        // the request came in; the JWT filter does not run again for it.
                        .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                        .requestMatchers("/api/v1/auth/**", "/error", "/api/v1/movies/**", "/api/v1/emotions/**", "/api/webhook/stripe/**",
                                "/actuator/health", "/actuator/health/liveness",
                                // P4.4: plan limits for the public pricing page.
                                "/api/v1/plans",
                                // F-01: opening an invite link and the guest's own session (guest token checked
                                // in GuestSessionController; it is never accepted anywhere else).
                                "/api/v1/invites/preview", "/api/v1/invites/guest", "/api/v1/guest/**")
                        .permitAll()
                        .requestMatchers("/api/admin/**").hasAuthority(Role.ADMIN.name())
                        .anyRequest().authenticated())
                // IMP-04 (D-20, T-06): API callers get a 401 problem, never the 302 to Google's login page.
                .exceptionHandling(ex -> ex.defaultAuthenticationEntryPointFor(
                        SecurityConfiguration::writeUnauthorizedProblem,
                        new AntPathRequestMatcher("/api/**")))
                .sessionManagement(sess -> sess.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authenticationProvider(authenticationProvider)
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
                // IMP-05: limits run after the JWT filter so per-user keys are known.
                .addFilterAfter(new RateLimitFilter(rateLimiter, rateLimitProperties, loadTestSeedEnabled), JwtAuthenticationFilter.class)
                .oauth2Login(oauth2 -> oauth2
                        .authorizationEndpoint(auth -> auth
                                .authorizationRequestResolver(customAuthorizationRequestResolver())
                        )
                        .successHandler(oAuth2LoginSuccessHandler)
                        // IMP-03 (D-06, T-07): no stack trace or message to the browser; log and redirect.
                        .failureHandler((request, response, exception) -> {
                            log.warn("OAuth2 login failed: {}", exception.getMessage());
                            response.sendRedirect(frontendUrl + OAuth2LoginSuccessHandler.OAUTH_FAILED_PATH);
                        }));

        return http.build();
    }

    static final String UNAUTHORIZED_DETAIL = "Please sign in to continue.";

    private static void writeUnauthorizedProblem(HttpServletRequest request, HttpServletResponse response,
                                                 AuthenticationException exception) throws IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Unauthorized\",\"status\":401,"
                + "\"detail\":\"" + UNAUTHORIZED_DETAIL + "\",\"message\":\"" + UNAUTHORIZED_DETAIL + "\",\"code\":\"UNAUTHORIZED\"}");
    }

    private OAuth2AuthorizationRequestResolver customAuthorizationRequestResolver() {
        DefaultOAuth2AuthorizationRequestResolver resolver =
                new DefaultOAuth2AuthorizationRequestResolver(
                        clientRegistrationRepository,
                        "/oauth2/authorization"
                );
        resolver.setAuthorizationRequestCustomizer(customizer -> {
            customizer.additionalParameters(params -> params.put("prompt", "select_account"));
        });
        return resolver;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(previousFrontendUrl == null || previousFrontendUrl.isBlank()
                ? List.of(frontendUrl) : List.of(frontendUrl, previousFrontendUrl));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "Origin", "X-Requested-With",
                "X-Guest-Token"));
        configuration.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
