package com.cinex.catalog.legacy.service;

import com.cinex.catalog.legacy.dto.GoogleTheatreResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import com.cinex.catalog.legacy.config.ExternalApiRestClientFactory;
import com.cinex.catalog.legacy.config.ExternalApiRetry;

import java.util.ArrayList;
import java.util.List;
import java.time.Duration;

@Component
public class GooglePlacesClient {
    private final RestClient client;
    private final ObjectMapper mapper;
    private final String apiKey;
    private final io.github.resilience4j.circuitbreaker.CircuitBreaker circuitBreaker;

    public GooglePlacesClient(ObjectMapper mapper, ExternalApiRestClientFactory clientFactory,
                              @Value("${google.places.api-key:}") String apiKey,
                              @Value("${google.places.base-url:https://places.googleapis.com/v1}") String baseUrl,
                              @Value("${cinex.external-api.google-places.sliding-window-size:10}") int slidingWindowSize,
                              @Value("${cinex.external-api.google-places.minimum-number-of-calls:5}") int minimumNumberOfCalls,
                              @Value("${cinex.external-api.google-places.failure-rate-threshold:50}") float failureRateThreshold,
                              @Value("${cinex.external-api.google-places.open-state-wait:30s}") Duration openStateWait,
                              CircuitBreakerRegistry circuitBreakerRegistry) {
        this.client = clientFactory.create().mutate().baseUrl(baseUrl).build();
        this.mapper = mapper;
        this.apiKey = apiKey;
        CircuitBreakerConfig breakerConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(slidingWindowSize)
                .minimumNumberOfCalls(minimumNumberOfCalls)
                .failureRateThreshold(failureRateThreshold)
                .waitDurationInOpenState(openStateWait)
                .permittedNumberOfCallsInHalfOpenState(1)
                .recordException(ExternalApiRetry::isRetryable)
                .ignoreException(ExternalApiRetry::isIgnoredForCircuitBreaker)
                .build();
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker("googlePlacesDiscovery", breakerConfig);
    }

    @RateLimiter(name = "googlePlaces")
    public List<GoogleTheatreResponse> searchMovieTheatres(String city, int pageSize, String pageToken) {
        if (apiKey.isBlank()) return List.of();
        try {
            return circuitBreaker.executeSupplier(() -> fetchMovieTheatres(city, pageSize, pageToken));
        } catch (RuntimeException failure) {
            // Discovery is optional: degrade without synthesizing theatre data.
            org.slf4j.LoggerFactory.getLogger(GooglePlacesClient.class).warn(
                    "Google Places discovery degraded ({})", ExternalApiRetry.failureCategory(failure));
            return List.of();
        }
    }

    private List<GoogleTheatreResponse> fetchMovieTheatres(String city, int pageSize, String pageToken) {
        String body = mapper.createObjectNode().put("textQuery", "movie theatres in " + city + ", India")
                .put("pageSize", pageSize).put("languageCode", "en")
                .put("includePureServiceAreaBusinesses", false)
                .toString();
        String response = client.post().uri(uri -> uri.path("/places:searchText")
                        .queryParamIfPresent("pageToken", java.util.Optional.ofNullable(pageToken).filter(t -> !t.isBlank())).build())
                .contentType(MediaType.APPLICATION_JSON).header("X-Goog-Api-Key", apiKey)
                .header("X-Goog-FieldMask", "places.id,places.displayName,places.formattedAddress,places.location,places.rating,places.nationalPhoneNumber,places.websiteUri,places.googleMapsUri,nextPageToken")
                .body(body).retrieve().body(String.class);
        try {
            JsonNode root = mapper.readTree(response);
            List<GoogleTheatreResponse> theatres = new ArrayList<>();
            for (JsonNode place : root.path("places")) {
                GoogleTheatreResponse item = new GoogleTheatreResponse();
                item.setPlaceId(text(place, "id"));
                item.setName(place.path("displayName").path("text").asText("Cinema"));
                item.setAddress(text(place, "formattedAddress"));
                item.setLatitude(number(place.path("location"), "latitude"));
                item.setLongitude(number(place.path("location"), "longitude"));
                item.setRating(place.has("rating") ? place.get("rating").asDouble() : null);
                item.setPhoneNumber(text(place, "nationalPhoneNumber"));
                item.setWebsiteUri(text(place, "websiteUri"));
                item.setGoogleMapsUri(text(place, "googleMapsUri"));
                theatres.add(item);
            }
            return theatres;
        } catch (Exception ex) {
            throw new RestClientException("Invalid Google Places response", ex);
        }
    }

    private static String text(JsonNode node, String field) { return node.hasNonNull(field) ? node.get(field).asText() : null; }
    private static Double number(JsonNode node, String field) { return node.has(field) ? node.get(field).asDouble() : null; }
}

