package com.cinex.gateway;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import org.springframework.web.server.ServerWebExchange;

import com.cinex.contracts.ApiErrorResponse;
import tools.jackson.databind.ObjectMapper;
import reactor.core.publisher.Mono;

@Configuration
public class GatewaySecurityConfig {
    private static final String[] PUBLIC_GET = {
            "/api/movies/**", "/api/search/**", "/api/theatres/**", "/api/shows/**",
            "/api/tmdb/**", "/api/media/**", "/api/seats/screen/**", "/api/movieglu/**",
            "/api/external/bookmyshow/**", "/api/cities", "/api/cities/search", "/api/meta/version"
    };

    @Bean
    ReactiveJwtDecoder clerkJwtDecoder(
            @Value("${cinex.gateway.security.jwks-url:}") String jwksUrl,
            @Value("${cinex.gateway.security.issuer:}") String issuer,
            @Value("${cinex.gateway.security.audience:}") String audience,
            @Value("${cinex.gateway.security.authorized-parties:}") String authorizedParties) {
        if (jwksUrl.isBlank() || issuer.isBlank()) {
            return token -> Mono.error(new JwtException("Clerk JWT verification is not configured"));
        }
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withJwkSetUri(jwksUrl)
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
        validators.add(JwtValidators.createDefaultWithIssuer(issuer));
        validators.add(jwt -> jwt.getSubject() != null && !jwt.getSubject().isBlank()
                ? OAuth2TokenValidatorResult.success()
                : invalid("JWT subject is missing"));
        if (!audience.isBlank()) {
            validators.add(jwt -> jwt.getAudience().contains(audience.trim())
                    ? OAuth2TokenValidatorResult.success() : invalid("JWT audience is not authorized"));
        }
        Set<String> allowedParties = csvSet(authorizedParties);
        if (!allowedParties.isEmpty()) {
            validators.add(jwt -> allowedParties.contains(jwt.getClaimAsString("azp"))
                    ? OAuth2TokenValidatorResult.success() : invalid("JWT authorized party is not allowed"));
        }
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
        return decoder;
    }

    @Bean
    SecurityWebFilterChain gatewaySecurity(
            ServerHttpSecurity http,
            ReactiveJwtDecoder decoder,
            ObjectMapper objectMapper) {
        Converter<Jwt, Mono<AbstractAuthenticationToken>> authorities = jwt -> {
            List<SimpleGrantedAuthority> roles = new ArrayList<>();
            roles.add(new SimpleGrantedAuthority("ROLE_USER"));
            if (hasAdminRole(jwt)) roles.add(new SimpleGrantedAuthority("ROLE_ADMIN"));
            return Mono.just(new UsernamePasswordAuthenticationToken(jwt.getSubject(), jwt, roles));
        };

        ServerAuthenticationEntryPoint entryPoint = (exchange, exception) -> writeError(
                exchange, HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication is required or the token is invalid", objectMapper);
        ServerAccessDeniedHandler deniedHandler = (exchange, exception) -> writeError(
                exchange, HttpStatus.FORBIDDEN, "FORBIDDEN", "You are not allowed to access this resource", objectMapper);

        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .authorizeExchange(auth -> {
                    auth.pathMatchers(HttpMethod.OPTIONS, "/**").permitAll();
                    auth.pathMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll();
                    auth.pathMatchers(HttpMethod.GET, PUBLIC_GET).permitAll();
                    auth.pathMatchers(HttpMethod.POST, "/api/payments/webhook", "/api/auth/**", "/api/ai/chat", "/api/ai/feedback").permitAll();
                    auth.pathMatchers("/ws/**").permitAll(); // STOMP CONNECT is authenticated by the monolith.
                    auth.pathMatchers("/api/admin/**", "/api/cache/**", "/actuator/**", "/swagger-ui/**", "/v3/api-docs/**").hasRole("ADMIN");
                    auth.pathMatchers(HttpMethod.POST, "/api/shows/*/seats/lock").hasAnyRole("USER", "ADMIN");
                    auth.pathMatchers(HttpMethod.DELETE, "/api/shows/*/seats/lock").hasAnyRole("USER", "ADMIN");
                    auth.pathMatchers("/api/bookings/**", "/api/payments/**", "/api/tickets/**", "/api/wallet/**", "/api/coupons/**").hasAnyRole("USER", "ADMIN");
                    auth.anyExchange().authenticated();
                })
                .exceptionHandling(ex -> ex.authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(authorities).jwtDecoder(decoder)))
                .build();
    }

    @Bean
    CorsWebFilter corsWebFilter(@Value("${cinex.gateway.security.allowed-origins}") String origins) {
        List<String> allowed = csvSet(origins).stream().toList();
        if (allowed.isEmpty() || allowed.stream().anyMatch(origin -> origin.contains("*")
                || !(origin.startsWith("https://") || origin.startsWith("http://")))) {
            throw new IllegalArgumentException("CORS requires explicit HTTP(S) origins; wildcard origins are not allowed");
        }
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowed);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD"));
        config.setAllowedHeaders(List.of("*"));
        config.setExposedHeaders(List.of("X-Correlation-ID", "X-RateLimit-Limit", "X-RateLimit-Remaining", "Retry-After"));
        config.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return new CorsWebFilter(source);
    }

    private static OAuth2TokenValidatorResult invalid(String description) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", description, null));
    }

    private static Set<String> csvSet(String csv) {
        if (csv == null || csv.isBlank()) return Set.of();
        return java.util.Arrays.stream(csv.split(",")).map(String::trim).filter(value -> !value.isEmpty()).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private static boolean hasAdminRole(Jwt jwt) {
        if ("ADMIN".equalsIgnoreCase(jwt.getClaimAsString("role"))) return true;
        if ("ADMIN".equalsIgnoreCase(jwt.getClaimAsString("org_role"))) return true;
        for (String claim : List.of("public_metadata", "metadata")) {
            Object value = jwt.getClaims().get(claim);
            if (value instanceof Map<?, ?> map && "ADMIN".equalsIgnoreCase(String.valueOf(map.get("role")))) return true;
        }
        return false;
    }

    private static Mono<Void> writeError(ServerWebExchange exchange, HttpStatus status, String code,
                                         String message, ObjectMapper mapper) {
        String correlationId = exchange.getRequest().getHeaders().getFirst("X-Correlation-ID");
        byte[] body;
        try {
            body = mapper.writeValueAsBytes(new ApiErrorResponse(code, message, correlationId));
        } catch (Exception serializationFailure) {
            body = ("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        }
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        exchange.getResponse().getHeaders().set("Cache-Control", "no-store");
        return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(body)));
    }
}
