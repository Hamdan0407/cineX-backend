package com.cinex.catalog.legacy.service;

import com.cinex.catalog.legacy.config.TmdbProperties;
import com.cinex.catalog.legacy.config.ExternalApiRetry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.time.Duration;

/**
 * Fetches TMDB's official Now Playing catalogue for India (region=IN).
 */
@Slf4j
@Service
public class TmdbNowPlayingService {

    public static final String REGION = "IN";
    public static final String LANGUAGE = "en-US";
    private static final int DEFAULT_MAX_PAGES = 3;

    private final TmdbProperties tmdbProperties;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;
    private final ExternalApiRetry retry;
    private final CircuitBreaker circuitBreaker;

    public TmdbNowPlayingService(TmdbProperties tmdbProperties, ObjectMapper objectMapper,
                                 com.cinex.catalog.legacy.config.ExternalApiRestClientFactory clientFactory,
                                 ExternalApiRetry retry, CircuitBreakerRegistry registry,
                                 @org.springframework.beans.factory.annotation.Value("${cinex.external-api.tmdb.open-state-wait:5s}") Duration openStateWait) {
        this.tmdbProperties = tmdbProperties;
        this.objectMapper = objectMapper;
        this.restClient = clientFactory.create();
        this.retry = retry;
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowSize(10).minimumNumberOfCalls(5).failureRateThreshold(50)
                .waitDurationInOpenState(openStateWait).permittedNumberOfCallsInHalfOpenState(1)
                .recordException(ExternalApiRetry::isRetryable)
                .ignoreException(ExternalApiRetry::isIgnoredForCircuitBreaker).build();
        this.circuitBreaker = registry.circuitBreaker("catalogTmdbNowPlaying", config);
    }

    public List<JsonNode> fetchNowPlayingMovies() {
        return fetchNowPlayingMovies(DEFAULT_MAX_PAGES);
    }

    public List<JsonNode> fetchNowPlayingMovies(int maxPages) {
        return fetchMovies("now_playing", maxPages);
    }

    public List<JsonNode> fetchUpcomingMovies() {
        return fetchUpcomingMovies(DEFAULT_MAX_PAGES);
    }

    public List<JsonNode> fetchUpcomingMovies(int maxPages) {
        return fetchMovies("upcoming", maxPages);
    }

    private List<JsonNode> fetchMovies(String endpoint, int maxPages) {
        String apiKey = tmdbProperties.getApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            log.warn("TMDB API key is not configured");
            return List.of();
        }

        List<JsonNode> collected = new ArrayList<>();
        Set<Long> seen = new HashSet<>();

        for (int page = 1; page <= Math.max(1, maxPages); page++) {
            List<JsonNode> pageResults = fetchPage(apiKey, endpoint, page);
            if (pageResults.isEmpty()) {
                break;
            }
            for (JsonNode movie : pageResults) {
                if (movie != null && movie.has("id")) {
                    long id = movie.get("id").asLong();
                    if (seen.add(id)) {
                        collected.add(movie);
                    }
                }
            }
        }

        collected.sort(Comparator.comparingDouble(
                (JsonNode movie) -> movie.has("popularity") ? movie.get("popularity").asDouble() : 0.0
        ).reversed());

        log.info("TMDB {} region={} returned {} movies", endpoint, REGION, collected.size());
        return collected;
    }

    private List<JsonNode> fetchPage(String apiKey, String endpoint, int page) {
        String url = UriComponentsBuilder
                .fromUriString(tmdbProperties.getBaseUrl() + "/movie/" + endpoint)
                .queryParam("api_key", apiKey)
                .queryParam("region", REGION)
                .queryParam("language", LANGUAGE)
                .queryParam("page", page)
                .build()
                .toUriString();

        try {
            String body = circuitBreaker.executeSupplier(() -> retry.execute("TMDB", () ->
                    restClient.get().uri(url).retrieve().body(String.class)));
            if (body == null || body.isBlank()) return List.of();
            JsonNode root = objectMapper.readTree(body);
            if (root != null && root.path("results").isArray()) {
                List<JsonNode> results = new ArrayList<>();
                root.path("results").forEach(results::add);
                return results;
            }
            log.warn("TMDB {} page {} returned an unexpected response shape", endpoint, page);
        } catch (RestClientException ex) {
            log.warn("TMDB {} page {} failed ({})", endpoint, page, ExternalApiRetry.failureCategory(ex));
        } catch (Exception ex) {
            log.warn("TMDB {} page {} response could not be decoded ({})", endpoint, page,
                    ex.getClass().getSimpleName());
        }
        return List.of();
    }
}

