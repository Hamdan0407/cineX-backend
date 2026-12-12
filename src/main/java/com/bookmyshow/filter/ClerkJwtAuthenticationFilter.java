package com.bookmyshow.filter;

import com.auth0.jwk.Jwk;
import com.auth0.jwk.JwkException;
import com.auth0.jwk.JwkProvider;
import com.auth0.jwk.JwkProviderBuilder;
import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.auth0.jwt.interfaces.Verification;
import com.bookmyshow.config.SecurityErrorResponseHandler;
import com.bookmyshow.security.ClerkJwtRoleResolver;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URL;
import java.security.interfaces.RSAPublicKey;
import java.util.Date;
import java.util.List;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

/**
 * Security Filter that intercepts incoming REST API requests, extracts the Bearer JWT token
 * issued by Clerk, validates token signature, expiration and structure, and populates Spring Security's SecurityContext.
 */
@Slf4j
@RequiredArgsConstructor
public class ClerkJwtAuthenticationFilter extends OncePerRequestFilter {

    private static final int MAX_BEARER_TOKEN_LENGTH = 4096;

    private final SecurityErrorResponseHandler securityErrorResponseHandler;

    @Value("${clerk.jwks-url:}")
    private String jwksUrl;

    @Value("${clerk.issuer:}")
    private String issuer;

    @Value("${clerk.audience:}")
    private String audience = "";

    @Value("${clerk.authorized-parties:${CORS_ALLOWED_ORIGINS:https://cinextickets.in,https://www.cinextickets.in}}")
    private String authorizedParties = "";

    private volatile JwkProvider provider;

    private synchronized JwkProvider getJwkProvider() {
        if (provider == null) {
            try {
                provider = new JwkProviderBuilder(new URL(jwksUrl))
                        .cached(10, 1, TimeUnit.HOURS)
                        .rateLimited(10, 1, TimeUnit.MINUTES)
                        .timeouts(2000, 2000)
                        .build();
            } catch (Exception e) {
                throw new IllegalStateException("Invalid CLERK_JWKS_URL configuration", e);
            }
        }
        return provider;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!"GET".equalsIgnoreCase(request.getMethod())) {
            return false;
        }
        String path = request.getServletPath();
        if (path == null || path.isEmpty()) {
            path = request.getRequestURI().substring(request.getContextPath().length());
        }
        // Only exact public routes skip authentication; operations, docs and nested routes
        // must process Bearer tokens even when their authorization rules permit guests.
        return path.equals("/actuator/health") || path.equals("/actuator/health/liveness")
                || path.equals("/actuator/health/readiness")
                || path.equals("/api/cities") || path.equals("/api/cities/search");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            Authentication existingAuth = SecurityContextHolder.getContext().getAuthentication();
            if (existingAuth == null || !existingAuth.isAuthenticated()
                    || "anonymousUser".equals(existingAuth.getPrincipal())) {
                log.warn("Missing or invalid Authorization header on protected endpoint: {}", request.getRequestURI());
                SecurityContextHolder.clearContext();
            }
            filterChain.doFilter(request, response);
            return;
        }

        try {
            Authentication authentication = authenticate(authHeader.substring(7).trim());
            request.setAttribute("authenticatedClerkUserId", authentication.getName());
            SecurityContextHolder.getContext().setAuthentication(authentication);
            // Attribute subsequent log lines to the verified Clerk subject. MdcLoggingFilter owns the
            // MDC lifecycle and clears it after the request, so nothing leaks between requests.
            MDC.put("userId", authentication.getName());
            log.debug("Authenticated Clerk user [{}] with authorities {}", authentication.getName(), authentication.getAuthorities());
        } catch (IllegalStateException e) {
            log.error("Clerk JWT verification configuration is unavailable");
            SecurityContextHolder.clearContext();
            securityErrorResponseHandler.writeError(response, HttpStatus.INTERNAL_SERVER_ERROR, "Authentication configuration error");
            return;
        } catch (BadCredentialsException e) {
            log.warn("Rejected Clerk JWT credentials");
            SecurityContextHolder.clearContext();
            securityErrorResponseHandler.writeError(response, HttpStatus.UNAUTHORIZED, e.getMessage());
            return;
        } catch (JWTVerificationException e) {
            log.warn("Rejected Clerk JWT signature or claims");
            SecurityContextHolder.clearContext();
            securityErrorResponseHandler.writeError(response, HttpStatus.UNAUTHORIZED, "Invalid JWT token");
            return;
        } catch (Exception e) {
            log.error("JWT authentication failed ({})", e.getClass().getSimpleName());
            SecurityContextHolder.clearContext();
            securityErrorResponseHandler.writeError(response, HttpStatus.UNAUTHORIZED, "Authentication failed");
            return;
        }

        filterChain.doFilter(request, response);
    }

    /** Validates a Clerk JWT for HTTP and STOMP CONNECT authentication. */
    public Authentication authenticate(String token) {
        if (token == null || token.isBlank()) {
            throw new BadCredentialsException("Missing JWT token");
        }
        if (token.length() > MAX_BEARER_TOKEN_LENGTH) {
            throw new BadCredentialsException("JWT token is too large");
        }
        if (issuer == null || issuer.isBlank() || jwksUrl == null || jwksUrl.isBlank()) {
            throw new IllegalStateException("CLERK_ISSUER and CLERK_JWKS_URL must be configured");
        }
        DecodedJWT jwt = JWT.decode(token);
        if (jwt.getExpiresAt() == null || jwt.getExpiresAt().before(new Date())) {
            throw new BadCredentialsException("Expired JWT token");
        }

        if (!"RS256".equals(jwt.getAlgorithm())) {
            throw new BadCredentialsException("Unsupported JWT algorithm");
        }
        if (jwt.getKeyId() == null || jwt.getKeyId().isBlank()) {
            throw new BadCredentialsException("JWT key ID is missing");
        }
        try {
            Jwk jwk = getJwkProvider().get(jwt.getKeyId());
            if (!"RSA".equals(jwk.getType())
                    || (jwk.getAlgorithm() != null && !"RS256".equals(jwk.getAlgorithm()))) {
                throw new BadCredentialsException("Unsupported signing key");
            }
            Algorithm algorithm = Algorithm.RSA256((RSAPublicKey) jwk.getPublicKey(), null);
            Verification verification = JWT.require(algorithm).withIssuer(issuer);
            if (audience != null && !audience.isBlank()) {
                verification.withAudience(audience.trim());
            }
            jwt = verification.build().verify(token);
        } catch (JwkException e) {
            throw new BadCredentialsException("Invalid JWT token", e);
        }
        if (authorizedParties != null && !authorizedParties.isBlank()) {
            String azp = jwt.getClaim("azp").asString();
            if (azp == null || Arrays.stream(authorizedParties.split(","))
                    .map(String::trim).filter(party -> !party.isEmpty()).noneMatch(azp::equals)) {
                throw new BadCredentialsException("Unauthorized JWT party");
            }
        }

        String clerkUserId = jwt.getSubject();
        if (clerkUserId == null || clerkUserId.isBlank()) {
            throw new BadCredentialsException("JWT subject is missing");
        }
        List<SimpleGrantedAuthority> authorities = ClerkJwtRoleResolver.isAdmin(jwt)
                ? List.of(new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("ROLE_USER"))
                : List.of(new SimpleGrantedAuthority("ROLE_USER"));
        return new UsernamePasswordAuthenticationToken(clerkUserId, null, authorities);
    }
    
}
