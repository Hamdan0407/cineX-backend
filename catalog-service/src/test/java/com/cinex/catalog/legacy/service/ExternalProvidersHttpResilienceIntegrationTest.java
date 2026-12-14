package com.cinex.catalog.legacy.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.cinex.catalog.legacy.config.ExternalApiRestClientFactory;
import com.cinex.catalog.legacy.config.ExternalApiRetry;
import com.cinex.catalog.legacy.config.TmdbProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.observation.ObservationRegistry;

class ExternalProvidersHttpResilienceIntegrationTest {
    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicReference<Integer> status = new AtomicReference<>(200);
    private final AtomicReference<String> body = new AtomicReference<>("{\"results\":[{\"id\":42,\"popularity\":8}]}");
    private final AtomicReference<String> providerMessage = new AtomicReference<>("upstream detail");
    private final AtomicReference<Long> delayMillis = new AtomicReference<>(0L);
    private HttpServer server;
    private String baseUrl;
    private ObjectMapper mapper;
    private ExternalApiRetry retry;
    private CircuitBreakerRegistry breakers;

    @BeforeEach
    void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool(task -> {
            Thread thread = new Thread(task, "provider-stub");
            thread.setDaemon(true);
            return thread;
        }));
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            String delay = delayMillis.get().toString();
            try {
                Thread.sleep(Long.parseLong(delay));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            exchange.getResponseHeaders().set("MG-message", providerMessage.get());
            byte[] bytes = body.get().getBytes(StandardCharsets.UTF_8);
            try {
                exchange.sendResponseHeaders(status.get(), bytes.length);
                exchange.getResponseBody().write(bytes);
            } catch (IOException clientTimedOut) {
                // A read-timeout test intentionally closes the client before this stub writes.
            } finally {
                exchange.close();
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        mapper = new ObjectMapper();
        retry = new ExternalApiRetry(2, Duration.ZERO);
        breakers = CircuitBreakerRegistry.ofDefaults();
        requests.set(0);
        status.set(200);
        body.set("{\"results\":[{\"id\":42,\"popularity\":8}]}");
        providerMessage.set("upstream detail");
        delayMillis.set(0L);
    }

    @AfterEach
    void stopStub() {
        server.stop(0);
    }

    @Test
    void tmdbUsesSafeFallbacksRetriesTransientGetsAndRecoversCircuit() throws Exception {
        TmdbProperties properties = new TmdbProperties();
        properties.setBaseUrl(baseUrl + "/3");
        properties.setApiKey("stub-tmdb-credential");
        TmdbNowPlayingService tmdb = tmdb(properties, factory(Duration.ofMillis(120)));

        assertEquals(42L, tmdb.fetchNowPlayingMovies(1).get(0).path("id").asLong());
        assertEquals(1, requests.get());

        properties.setApiKey("");
        assertTrue(tmdb.fetchNowPlayingMovies(1).isEmpty());
        assertEquals(1, requests.get(), "Missing credentials must not call TMDB");
        properties.setApiKey("invalid-stub-credential");

        status.set(401);
        body.set("{\"error\":\"credential must not be echoed\"}");
        providerMessage.set("stub-tmdb-credential");
        requests.set(0);
        assertTrue(tmdb.fetchNowPlayingMovies(1).isEmpty());
        assertEquals(1, requests.get(), "Authentication errors must not be retried");
        assertEquals(0, breakers.circuitBreaker("unused").getMetrics().getNumberOfFailedCalls());

        status.set(429);
        requests.set(0);
        assertTrue(tmdb.fetchNowPlayingMovies(1).isEmpty());
        assertEquals(2, requests.get(), "429 GET retry count must remain bounded");

        status.set(503);
        requests.set(0);
        assertTrue(tmdb.fetchNowPlayingMovies(1).isEmpty());
        assertEquals(2, requests.get(), "503 GET retry count must remain bounded");

        status.set(200);
        body.set("not-json");
        requests.set(0);
        assertTrue(tmdb.fetchNowPlayingMovies(1).isEmpty());
        assertEquals(1, requests.get(), "Malformed payloads are not retried");
        body.set("");
        requests.set(0);
        assertTrue(tmdb.fetchNowPlayingMovies(1).isEmpty());
        assertEquals(1, requests.get(), "Empty payloads are handled safely");

        body.set("{\"results\":[{\"id\":42,\"popularity\":8}]}");
        delayMillis.set(350L);
        requests.set(0);
        assertTrue(tmdb.fetchNowPlayingMovies(1).isEmpty());
        assertEquals(2, requests.get(), "Read timeouts retry at most once");
        delayMillis.set(0L);

        CircuitBreaker breaker = breakers.circuitBreaker("catalogTmdbNowPlaying");
        status.set(500);
        for (int i = 0; i < 5; i++) assertTrue(tmdb.fetchNowPlayingMovies(1).isEmpty());
        assertEquals(CircuitBreaker.State.OPEN, breaker.getState());
        int failedRequestCount = requests.get();
        status.set(200);
        Thread.sleep(30);
        assertEquals(42L, tmdb.fetchNowPlayingMovies(1).get(0).path("id").asLong());
        assertEquals(CircuitBreaker.State.CLOSED, breaker.getState());
        assertEquals(failedRequestCount + 1, requests.get(), "Half-open recovery should make one probe");
    }

    @Test
    void tmdbConnectionRefusalReturnsEmptyWithoutProviderCredentialsLeak() {
        TmdbProperties properties = new TmdbProperties();
        properties.setBaseUrl("http://127.0.0.1:1/3");
        properties.setApiKey("private-test-value");
        TmdbNowPlayingService tmdb = tmdb(properties, factory(Duration.ofMillis(80)));
        assertTrue(tmdb.fetchNowPlayingMovies(1).isEmpty());
        assertEquals(0, requests.get(), "A refused local connection must not reach the HTTP stub");
    }

    @Test
    void movieGluHasSafeCredentialAndHttpFallbacksAndBoundedGetRetries() {
        MovieGluClient missing = movieGlu("", "", "", factory(Duration.ofMillis(120)));
        assertEquals("UNCONFIGURED", missing.get("films", Map.of()).path("state").asText());
        assertEquals(0, requests.get());

        MovieGluClient client = movieGlu("stub-client", "stub-key", "stub-auth", factory(Duration.ofMillis(120)));
        body.set("{\"films\":[{\"film_id\":7}]}");
        JsonNode success = client.get("films", Map.of());
        assertEquals(7, success.path("films").get(0).path("film_id").asInt());
        assertEquals(1, requests.get());

        requests.set(0);
        status.set(200);
        body.set("{");
        assertEquals("UNAVAILABLE", client.get("films", Map.of()).path("state").asText());
        assertEquals(1, requests.get(), "Malformed responses must not be retried");
        body.set("");
        requests.set(0);
        assertEquals("UNAVAILABLE", client.get("films", Map.of()).path("state").asText());
        assertEquals(1, requests.get(), "Empty responses must safely fall back");
        body.set("{\"films\":[]}");

        requests.set(0);
        status.set(401);
        providerMessage.set("stub-auth should never appear in client response");
        JsonNode unauthorized = client.get("films", Map.of());
        assertEquals("AUTH_REJECTED", unauthorized.path("state").asText());
        assertFalse(unauthorized.toString().contains("stub-auth"));
        assertEquals(1, requests.get(), "401 GET must not be retried");

        requests.set(0);
        status.set(200);
        body.set("{\"films\":[]}");
        delayMillis.set(350L);
        assertEquals("UNAVAILABLE", client.get("films", Map.of()).path("state").asText());
        assertEquals(2, requests.get(), "MovieGlu safe GET retries a bounded read timeout");
        delayMillis.set(0L);

        requests.set(0);
        status.set(429);
        assertEquals("QUOTA_EXCEEDED", client.get("films", Map.of()).path("state").asText());
        assertEquals(2, requests.get());

        requests.set(0);
        status.set(500);
        assertEquals("UNAVAILABLE", client.get("films", Map.of()).path("state").asText());
        assertEquals(2, requests.get());

        requests.set(0);
        status.set(503);
        assertEquals("UNAVAILABLE", client.get("films", Map.of()).path("state").asText());
        assertEquals(2, requests.get());

    }

    @Test
    void movieGluCircuitOpensAndRecoversAndConnectionFailureFallsBack() throws Exception {
        MovieGluClient client = movieGlu("stub-client", "stub-key", "stub-auth", factory(Duration.ofMillis(120)));
        status.set(500);
        for (int i = 0; i < 5; i++) assertEquals("UNAVAILABLE", client.get("films", Map.of()).path("state").asText());
        CircuitBreaker breaker = breakers.circuitBreaker("catalogMovieGlu");
        assertEquals(CircuitBreaker.State.OPEN, breaker.getState());
        int callsAtOpen = requests.get();
        assertEquals("UNAVAILABLE", client.get("films", Map.of()).path("state").asText());
        assertEquals(callsAtOpen, requests.get(), "Open circuit must avoid provider calls");

        status.set(200);
        body.set("{\"films\":[]}");
        Thread.sleep(30);
        assertTrue(client.get("films", Map.of()).path("films").isArray());
        assertEquals(CircuitBreaker.State.CLOSED, breaker.getState());

        MovieGluClient unreachable = new MovieGluClient(mapper, factory(Duration.ofMillis(80)), "client", "key",
                "authorization", "IN", "v201", "12;34", "http://127.0.0.1:1", retry,
                CircuitBreakerRegistry.ofDefaults(), Duration.ofMillis(10));
        assertEquals("UNAVAILABLE", unreachable.get("films", Map.of()).path("state").asText());
    }

    @Test
    void apifyMissingCredentialsAndFailuresAreSafeAndPostIsNeverRetried() {
        var redis = mock(StringRedisTemplate.class);
        var values = mock(ValueOperations.class);
        var caches = mock(CacheManager.class);
        var cache = mock(Cache.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        when(values.increment(anyString(), anyLong())).thenReturn(1L);
        when(caches.getCache(anyString())).thenReturn(cache);
        when(cache.get(anyString())).thenReturn(null);

        ApifyBookmyshowClient missing = apify("", redis, caches, factory(Duration.ofMillis(120)));
        assertEquals("UNCONFIGURED", read(missing.fetchMoviesJson("Chennai", 1, 10)).path("state").asText());
        assertEquals(0, requests.get());

        ApifyBookmyshowClient client = apify("stub-apify-token", redis, caches, factory(Duration.ofMillis(120)));
        status.set(401);
        body.set("{\"error\":\"credential rejected\"}");
        assertEquals("UNAVAILABLE", read(client.fetchMoviesJson("Chennai", 1, 10)).path("state").asText());
        assertEquals(1, requests.get(), "Apify actor POST must not be retried without provider idempotency support");

        requests.set(0);
        status.set(429);
        assertEquals("UNAVAILABLE", read(client.fetchMoviesJson("Chennai", 1, 10)).path("state").asText());
        assertEquals(1, requests.get());

        requests.set(0);
        status.set(200);
        body.set("[]");
        delayMillis.set(350L);
        assertEquals("UNAVAILABLE", read(client.fetchMoviesJson("Chennai", 1, 10)).path("state").asText());
        assertEquals(1, requests.get(), "Apify actor POST timeout must not be retried");
        delayMillis.set(0L);

        requests.set(0);
        status.set(500);
        assertEquals("UNAVAILABLE", read(client.fetchMoviesJson("Chennai", 1, 10)).path("state").asText());
        assertEquals(1, requests.get());

        requests.set(0);
        status.set(503);
        assertEquals("UNAVAILABLE", read(client.fetchMoviesJson("Chennai", 1, 10)).path("state").asText());
        assertEquals(1, requests.get());

        requests.set(0);
        status.set(200);
        body.set("not-json");
        assertEquals("UNAVAILABLE", read(client.fetchMoviesJson("Chennai", 1, 10)).path("state").asText());
        assertEquals(1, requests.get());
        assertFalse(client.fetchMoviesJson("Chennai", 1, 10).contains("stub-apify-token"));
    }

    @Test
    void apifyCircuitOpensRecoversAndDoesNotRetryActorPost() throws Exception {
        var redis = mock(StringRedisTemplate.class);
        var values = mock(ValueOperations.class);
        var caches = mock(CacheManager.class);
        var cache = mock(Cache.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(true);
        when(values.increment(anyString(), anyLong())).thenReturn(1L);
        when(caches.getCache(anyString())).thenReturn(cache);
        when(cache.get(anyString())).thenReturn(null);

        ApifyBookmyshowClient client = apify("stub-apify-token", redis, caches, factory(Duration.ofMillis(120)));
        status.set(503);
        for (int i = 0; i < 5; i++) {
            assertEquals("UNAVAILABLE", read(client.fetchMoviesJson("Chennai", 1, 10)).path("state").asText());
        }
        CircuitBreaker breaker = breakers.circuitBreaker("catalogApifyBookmyshow");
        assertEquals(CircuitBreaker.State.OPEN, breaker.getState());
        assertEquals(5, requests.get(), "Actor POST must be attempted only once per logical request");

        assertEquals("UNAVAILABLE", read(client.fetchMoviesJson("Chennai", 1, 10)).path("state").asText());
        assertEquals(5, requests.get(), "Open circuit must not start another actor run");
        status.set(200);
        body.set("[]");
        Thread.sleep(30);
        assertEquals("[]", client.fetchMoviesJson("Chennai", 1, 10));
        assertEquals(CircuitBreaker.State.CLOSED, breaker.getState());
        assertEquals(6, requests.get());
    }

    private TmdbNowPlayingService tmdb(TmdbProperties properties, ExternalApiRestClientFactory factory) {
        return new TmdbNowPlayingService(properties, mapper, factory, retry, breakers, Duration.ofMillis(15));
    }

    private MovieGluClient movieGlu(String client, String key, String auth, ExternalApiRestClientFactory factory) {
        return new MovieGluClient(mapper, factory, client, key, auth, "IN", "v201", "12;34", baseUrl,
                retry, breakers, Duration.ofMillis(15));
    }

    private ApifyBookmyshowClient apify(String token, StringRedisTemplate redis, CacheManager caches,
                                        ExternalApiRestClientFactory factory) {
        return new ApifyBookmyshowClient(mapper, factory, token, "stub-actor", baseUrl + "/v2", redis,
                caches, 1000, breakers, Duration.ofMillis(15));
    }

    private ExternalApiRestClientFactory factory(Duration readTimeout) {
        return new ExternalApiRestClientFactory(Duration.ofMillis(200), readTimeout, ObservationRegistry.NOOP,
                RestClient.builder());
    }

    private JsonNode read(String json) {
        try { return mapper.readTree(json); } catch (Exception exception) { throw new AssertionError(exception); }
    }
}
