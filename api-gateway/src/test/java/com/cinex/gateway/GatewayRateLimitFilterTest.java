package com.cinex.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;

import tools.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

class GatewayRateLimitFilterTest {
    @Test
    void enforcesPerClientLimitAndEmitsRetryHeaders() {
        GatewayRateLimitFilter filter = new GatewayRateLimitFilter(true, 2, 10, new ObjectMapper(), new SimpleMeterRegistry());
        AtomicInteger forwarded = new AtomicInteger();
        org.springframework.cloud.gateway.filter.GatewayFilterChain chain = exchange -> {
            forwarded.incrementAndGet();
            exchange.getResponse().setStatusCode(HttpStatus.OK);
            return exchange.getResponse().setComplete();
        };

        for (int index = 0; index < 2; index++) {
            var exchange = exchange("192.0.2.10");
            filter.filter(exchange, chain).block();
            assertEquals(200, exchange.getResponse().getStatusCode().value());
        }
        var limited = exchange("192.0.2.10");
        filter.filter(limited, chain).block();
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, limited.getResponse().getStatusCode());
        assertTrue(limited.getResponse().getHeaders().getFirst("Retry-After") != null);
        assertEquals(2, forwarded.get());
    }

    private static MockServerWebExchange exchange(String address) {
        return MockServerWebExchange.from(MockServerHttpRequest.get("/api/movies")
                .remoteAddress(new InetSocketAddress(address, 12345)).build());
    }
}
