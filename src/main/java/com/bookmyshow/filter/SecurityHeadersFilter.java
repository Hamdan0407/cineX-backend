package com.bookmyshow.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Production Security Hardening Filter for CineX.
 * Injects OWASP-recommended HTTP response headers for API and documentation responses.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
public class SecurityHeadersFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        
        // Prevent MIME-sniffing
        response.setHeader("X-Content-Type-Options", "nosniff");
        // Prevent Clickjacking
        response.setHeader("X-Frame-Options", "DENY");
        // Strict Transport Security (HSTS) - 1 year
        response.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains; preload");
        // CSP: no inline scripts, plugins, framing, or cross-origin form submissions.
        response.setHeader("Content-Security-Policy",
                "default-src 'self'; base-uri 'self'; object-src 'none'; frame-ancestors 'none'; " +
                "script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: https:; " +
                "font-src 'self' data: https:; connect-src 'self' https: wss:; form-action 'self'; " +
                "upgrade-insecure-requests");
        // Referrer Policy
        response.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
        // Disable browser capabilities unused by the ticketing API.
        response.setHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=(self)");

        filterChain.doFilter(request, response);
    }
}
