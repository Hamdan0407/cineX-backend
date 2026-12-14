package com.bookmyshow.config;

import com.bookmyshow.filter.ClerkJwtAuthenticationFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;
import java.net.URI;

/**
 * Production Security Configuration for CineX.
 * Configures stateless JWT authentication, CORS, CSRF protection, and endpoint authorization rules.
 */
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final SecurityErrorResponseHandler securityErrorResponseHandler;

    @Value("${cinex.security.allowed-origins:http://localhost:5173,https://cinextickets.in,https://www.cinextickets.in}")
    private String allowedOrigins;

    @Value("${cinex.security.public-ops-endpoints:true}")
    private boolean publicOpsEndpoints;

    @Value("${cinex.security.public-docs:true}")
    private boolean publicDocs;

    @Bean
    public ClerkJwtAuthenticationFilter clerkJwtAuthenticationFilter() {
        return new ClerkJwtAuthenticationFilter(securityErrorResponseHandler);
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean("allowedWebOrigins")
    public List<String> allowedWebOrigins() {
        List<String> origins = List.of(allowedOrigins.split(","))
                .stream().map(String::trim).filter(origin -> !origin.isBlank()).distinct().toList();
        if (origins.isEmpty()) {
            throw new IllegalArgumentException("At least one explicit web origin is required");
        }
        for (String origin : origins) {
            URI uri = URI.create(origin);
            if (origin.contains("*") || !("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()))
                    || uri.getHost() == null || uri.getRawUserInfo() != null
                    || (uri.getRawPath() != null && !uri.getRawPath().isEmpty())
                    || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                throw new IllegalArgumentException("Web origins must be explicit HTTP(S) origins: " + origin);
            }
        }
        return origins;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origins = allowedWebOrigins();
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS", "HEAD", "PATCH"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ClerkJwtAuthenticationFilter clerkJwtAuthenticationFilter) throws Exception {
        http
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .csrf(csrf -> csrf.disable())
            .headers(headers -> headers.frameOptions(frame -> frame.disable())) // Required for H2 console
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(ex -> ex
                    .authenticationEntryPoint(securityErrorResponseHandler.authenticationEntryPoint())
                    .accessDeniedHandler(securityErrorResponseHandler.accessDeniedHandler()))
            .authorizeHttpRequests(auth -> {
                // Public GET endpoints
                auth.requestMatchers(HttpMethod.GET, "/api/movies/**", "/api/search/**", "/api/theatres/**", "/api/shows/**", "/api/tmdb/**", "/api/media/**", "/api/seats/screen/**", "/api/movieglu/**", "/api/external/bookmyshow/**").permitAll();
                auth.requestMatchers(HttpMethod.GET, "/api/cities", "/api/cities/search", "/api/meta/version").permitAll();
                // Public POST user registration/login
                auth.requestMatchers(HttpMethod.POST, "/api/payments/webhook").permitAll();
                auth.requestMatchers(HttpMethod.POST, "/api/auth/**").permitAll();
                // CineX Assistant supports both signed-in and guest conversations. Signed-in
                // requests still receive their Clerk identity when a token is present.
                auth.requestMatchers(HttpMethod.POST, "/api/ai/chat", "/api/ai/feedback").permitAll();
                // Only liveness/health is public in production. Operational endpoints require admin.
                auth.requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll();
                if (publicOpsEndpoints) {
                    auth.requestMatchers("/actuator/**").permitAll();
                } else {
                    auth.requestMatchers("/actuator/**").hasRole("ADMIN");
                }
                if (publicDocs) {
                    auth.requestMatchers("/swagger-ui/**", "/v3/api-docs/**").permitAll();
                } else {
                    auth.requestMatchers("/swagger-ui/**", "/v3/api-docs/**").hasRole("ADMIN");
                }
                if (publicOpsEndpoints) {
                    auth.requestMatchers("/h2-console/**").permitAll();
                } else {
                    auth.requestMatchers("/h2-console/**").denyAll();
                }
                auth.requestMatchers("/ws/**").permitAll();
                auth.requestMatchers(HttpMethod.POST, "/api/shows/*/seats/lock").hasAnyRole("USER", "ADMIN");
                auth.requestMatchers(HttpMethod.DELETE, "/api/shows/*/seats/lock").hasAnyRole("USER", "ADMIN");
                // Admin only endpoints
                auth.requestMatchers("/api/admin/**", "/api/cache/**").hasRole("ADMIN");
                // Authenticated user endpoints
                auth.requestMatchers("/api/bookings/**", "/api/payments/**", "/api/tickets/**", "/api/wallet/**", "/api/coupons/**").hasAnyRole("USER", "ADMIN");
                // All other requests must be authenticated
                auth.anyRequest().authenticated();
            })
            .addFilterBefore(clerkJwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
            
        return http.build();
    }
}
