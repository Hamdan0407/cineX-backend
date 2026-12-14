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
    private static final java.util.concurrent.atomic.AtomicReference<String> responseBody = new java.util.concurrent.atomic.AtomicReference<>();
    private static final java.util.concurrent.atomic.AtomicLong delayMillis = new java.util.concurrent.atomic.AtomicLong();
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
        responseBody.set(null);
        delayMillis.set(0);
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

    @Test
    void missingCredentialsClientErrorsMalformedBodiesAndTimeoutsUseEmptyFallback() {
        GooglePlacesClient missing = client("", Duration.ofMillis(100));
        assertTrue(missing.searchMovieTheatres("Chennai", 10, null).isEmpty());
        assertEquals(0, requestCount.get(), "Missing credentials must not call Google");

        responseStatus.set(401);
        GooglePlacesClient invalid = client("stub-invalid-google-key", Duration.ofMillis(100));
        assertTrue(invalid.searchMovieTheatres("Chennai", 10, null).isEmpty());
        assertEquals(1, requestCount.get());
        assertEquals(CircuitBreaker.State.CLOSED,
                circuitBreakerRegistry.circuitBreaker("googlePlacesDiscovery").getState(),
                "A persistent credential error must not open the transient-failure circuit");

        responseStatus.set(503);
        assertTrue(invalid.searchMovieTheatres("Chennai", 10, null).isEmpty());
        assertEquals(2, requestCount.get(), "503 discovery error must degrade to no results");

        responseStatus.set(200);
        responseBody.set("not-json");
        requestCount.set(0);
        assertTrue(invalid.searchMovieTheatres("Chennai", 10, null).isEmpty());
        assertEquals(1, requestCount.get());
        responseBody.set("");
        assertTrue(invalid.searchMovieTheatres("Chennai", 10, null).isEmpty());

        responseBody.set(null);
        delayMillis.set(350);
        requestCount.set(0);
        GooglePlacesClient timeoutClient = client("stub-google-key", Duration.ofMillis(100));
        assertTrue(timeoutClient.searchMovieTheatres("Chennai", 10, null).isEmpty());
        assertEquals(1, requestCount.get(), "The metered Places POST must not be automatically retried");
    }

    private GooglePlacesClient client(String key, Duration readTimeout) {
        circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults();
        return new GooglePlacesClient(new ObjectMapper(),
                new ExternalApiRestClientFactory(Duration.ofMillis(100), readTimeout, ObservationRegistry.NOOP,
                        org.springframework.web.client.RestClient.builder()),
                key, "http://127.0.0.1:" + server.getAddress().getPort(), 10, 5, 50,
                Duration.ofMillis(10), circuitBreakerRegistry);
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
                try {
                    Thread.sleep(delayMillis.get());
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                int status = responseStatus.get();
                String configuredBody = responseBody.get();
                byte[] body = (configuredBody != null ? configuredBody : status == 200
                        ? "{\"places\":[{\"id\":\"stub-place\",\"displayName\":{\"text\":\"Stub Cinema\"}}]}"
                        : "{\"error\":\"stubbed upstream failure\"}").getBytes(StandardCharsets.UTF_8);
                try {
                    exchange.sendResponseHeaders(status, body.length);
                    exchange.getResponseBody().write(body);
                } catch (java.io.IOException timedOutClient) {
                    // The read-timeout test deliberately closes before the stub sends its response.
                } finally {
                    exchange.close();
                }
            });
            localServer.start();
            return localServer;
        } catch (Exception exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}

