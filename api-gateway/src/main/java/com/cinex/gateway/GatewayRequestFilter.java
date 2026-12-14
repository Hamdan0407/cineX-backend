package com.cinex.gateway;

import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

/** Removes client-supplied identity assertions and propagates a bounded correlation ID. */
@Component
public class GatewayRequestFilter implements GlobalFilter, Ordered {
    private static final Set<String> UNTRUSTED_IDENTITY_HEADERS = Set.of(
            "X-Clerk-User-Id", "X-User-Id", "X-User-Role", "X-User-Roles",
            "X-Authenticated-User", "X-Authenticated-Roles", "X-Auth-User", "X-Auth-Roles");
    private static final Pattern SAFE_CORRELATION_ID = Pattern.compile("[A-Za-z0-9._:-]{1,80}");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, org.springframework.cloud.gateway.filter.GatewayFilterChain chain) {
        String suppliedId = exchange.getRequest().getHeaders().getFirst("X-Correlation-ID");
        String correlationId = suppliedId != null && SAFE_CORRELATION_ID.matcher(suppliedId).matches()
                ? suppliedId : UUID.randomUUID().toString();
        exchange.getResponse().beforeCommit(() -> {
            exchange.getResponse().getHeaders().set("X-Correlation-ID", correlationId);
            return Mono.empty();
        });
        ServerWebExchange forwarded = exchange.mutate().request(request -> request.headers(headers -> {
            UNTRUSTED_IDENTITY_HEADERS.forEach(headers::remove);
            headers.set("X-Correlation-ID", correlationId);
        })).build();
        return chain.filter(forwarded);
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 20;
    }
}
