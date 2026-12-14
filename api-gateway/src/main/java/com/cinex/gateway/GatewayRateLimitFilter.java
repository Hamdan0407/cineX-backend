package com.cinex.gateway;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import com.cinex.contracts.ApiErrorResponse;
import tools.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import reactor.core.publisher.Mono;

/** Bounded per-process token bucket for local/initial edge protection. */
@Component
public class GatewayRateLimitFilter implements GlobalFilter, Ordered {
    private final ConcurrentHashMap<String, TokenBucket> buckets = new ConcurrentHashMap<>();
    private final int capacity;
    private final int maxClients;
    private final boolean enabled;
    private final ObjectMapper mapper;
    private final MeterRegistry meters;
    private final AtomicLong requests = new AtomicLong();

    public GatewayRateLimitFilter(
            @Value("${cinex.gateway.rate-limit.enabled:true}") boolean enabled,
            @Value("${cinex.gateway.rate-limit.requests-per-minute:120}") int capacity,
            @Value("${cinex.gateway.rate-limit.max-clients:10000}") int maxClients,
            ObjectMapper mapper,
            MeterRegistry meters) {
        if (capacity < 1 || maxClients < 1) throw new IllegalArgumentException("Gateway rate limit values must be positive");
        this.enabled = enabled;
        this.capacity = capacity;
        this.maxClients = maxClients;
        this.mapper = mapper;
        this.meters = meters;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, org.springframework.cloud.gateway.filter.GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        if (!enabled || path.equals("/actuator/health") || path.startsWith("/actuator/health/")) {
            return chain.filter(exchange);
        }
        String key = clientKey(exchange);
        long now = System.nanoTime();
        if ((requests.incrementAndGet() & 255L) == 0L) evictExpired(now);
        TokenBucket bucket = buckets.computeIfAbsent(key, ignored -> {
            if (buckets.size() >= maxClients) return buckets.computeIfAbsent("__bounded_overflow__", unused -> new TokenBucket(capacity, now));
            return new TokenBucket(capacity, now);
        });
        TokenBucket.Decision decision = bucket.consume(now, capacity);
        exchange.getResponse().getHeaders().set("X-RateLimit-Limit", Integer.toString(capacity));
        exchange.getResponse().getHeaders().set("X-RateLimit-Remaining", Integer.toString(decision.remaining()));
        if (!decision.allowed()) {
            meters.counter("cinex.gateway.rate_limited", "path", normalizePath(path)).increment();
            exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
            exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
            exchange.getResponse().getHeaders().set("Retry-After", Long.toString(Math.max(1, decision.retryAfterSeconds())));
            exchange.getResponse().getHeaders().set("Cache-Control", "no-store");
            String correlationId = exchange.getRequest().getHeaders().getFirst("X-Correlation-ID");
            try {
                byte[] body = mapper.writeValueAsBytes(new ApiErrorResponse("RATE_LIMITED", "Too many requests; try again shortly", correlationId));
                return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(body)));
            } catch (Exception serializationFailure) {
                return exchange.getResponse().setComplete();
            }
        }
        return chain.filter(exchange);
    }

    private String clientKey(ServerWebExchange exchange) {
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        if (remote == null || remote.getAddress() == null) return "unknown-client";
        return remote.getAddress().getHostAddress();
    }

    private static String normalizePath(String path) {
        if (path.startsWith("/api/bookings")) return "/api/bookings";
        if (path.startsWith("/api/payments")) return "/api/payments";
        if (path.startsWith("/api/shows")) return "/api/shows";
        return "/other";
    }

    private void evictExpired(long now) {
        buckets.entrySet().removeIf(entry -> !entry.getKey().equals("__bounded_overflow__")
                && entry.getValue().isIdle(now, Duration.ofMinutes(3).toNanos()));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 30;
    }

    private static final class TokenBucket {
        private double tokens;
        private long lastRefill;
        private long lastSeen;

        private TokenBucket(int initialTokens, long now) {
            this.tokens = initialTokens;
            this.lastRefill = now;
            this.lastSeen = now;
        }

        private synchronized Decision consume(long now, int capacity) {
            double elapsedSeconds = Math.max(0, now - lastRefill) / 1_000_000_000d;
            tokens = Math.min(capacity, tokens + elapsedSeconds * capacity / 60d);
            lastRefill = now;
            lastSeen = now;
            if (tokens >= 1d) {
                tokens -= 1d;
                return new Decision(true, (int) Math.floor(tokens), 0);
            }
            long retry = (long) Math.ceil((1d - tokens) * 60d / capacity);
            return new Decision(false, 0, retry);
        }

        private synchronized boolean isIdle(long now, long idleNanos) {
            return now - lastSeen > idleNanos;
        }

        private record Decision(boolean allowed, int remaining, long retryAfterSeconds) { }
    }
}
