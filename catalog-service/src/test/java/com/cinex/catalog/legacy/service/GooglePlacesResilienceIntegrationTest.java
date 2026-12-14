package com.cinex.catalog.legacy.service;

import com.cinex.catalog.legacy.dto.GoogleTheatreResponse;
import com.cinex.catalog.legacy.config.ExternalApiRestClientFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GooglePlacesResilienceIntegrationTest {
    private static final AtomicInteger responseStatus = new AtomicInteger(429);
    private static final AtomicInteger requestCount = new AtomicInteger();
    private static final HttpServer server = startServer();

    private CircuitBreakerRegistry circuitBreakerRegistry;
    private GooglePlacesClient googlePlacesClient;

    @BeforeEach
    void resetCircuitAndStub() {
        circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults();
        googlePlacesClient = new GooglePlacesClient(new ObjectMapper(),
                new ExternalApiRestClientFactory(Duration.ofSeconds(1), Duration.ofSeconds(1), ObservationRegistry.NOOP,
                        org.springframework.web.client.RestClient.builder()),
                "isolated-test-key", "http://127.0.0.1:" + server.getAddress().getPort(),
                10, 5, 50, Duration.ofMillis(10), circuitBreakerRegistry);
        responseStatus.set(429);
        requestCount.set(0);
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    @Test
    void rateLimitAndServerErrorsDegradeAndCircuitRecovers() throws InterruptedException {
        assertTrue(googlePlacesClient.searchMovieTheatres("Chennai", 10, null).isEmpty(),
                "429 must not be converted into fabricated discovery data");

        responseStatus.set(500);
        for (int i = 0; i < 4; i++) {
            assertTrue(googlePlacesClient.searchMovieTheatres("Chennai", 10, null).isEmpty());
        }
        assertEquals(5, requestCount.get(), "The local provider stub should receive every failed request");
        CircuitBreaker breaker = circuitBreakerRegistry.circuitBreaker("googlePlacesDiscovery");
        assertEquals(CircuitBreaker.State.OPEN, breaker.getState(), "Repeated upstream failures should open the breaker; failures="
                + breaker.getMetrics().getNumberOfFailedCalls() + ", minimum="
                + breaker.getCircuitBreakerConfig().getMinimumNumberOfCalls());
        assertTrue(googlePlacesClient.searchMovieTheatres("Chennai", 10, null).isEmpty(),
                "Open circuit should use the non-authoritative empty discovery fallback");

        responseStatus.set(200);
        Thread.sleep(30);
        List<GoogleTheatreResponse> recovered = googlePlacesClient.searchMovieTheatres("Chennai", 10, null);
        assertEquals(1, recovered.size());
        assertEquals("stub-place", recovered.get(0).getPlaceId());
        assertEquals(CircuitBreaker.State.CLOSED, breaker.getState());
    }

    private static HttpServer startServer() {
        try {
            HttpServer localServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            localServer.setExecutor(Executors.newCachedThreadPool(r -> {
                Thread thread = new Thread(r);
                thread.setDaemon(true);
                return thread;
            }));
            localServer.createContext("/places:searchText", exchange -> {
                requestCount.incrementAndGet();
                int status = responseStatus.get();
                byte[] body = (status == 200
                        ? "{\"places\":[{\"id\":\"stub-place\",\"displayName\":{\"text\":\"Stub Cinema\"}}]}"
                        : "{\"error\":\"stubbed upstream failure\"}").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            localServer.start();
            return localServer;
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}

