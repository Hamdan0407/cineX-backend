package com.cinex.catalog.legacy.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import com.cinex.catalog.legacy.config.ExternalApiRetry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import com.cinex.catalog.legacy.config.ExternalApiRestClientFactory;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.time.Duration;

@Component
@Slf4j
public class MovieGluClient {
    private final RestClient client;
    private final ObjectMapper mapper;
    private final String clientId, apiKey, authorization, territory, apiVersion, geolocation;
    private final ExternalApiRetry retry;
    private final CircuitBreaker circuitBreaker;

    public MovieGluClient(ObjectMapper mapper, ExternalApiRestClientFactory clientFactory,
                          @Value("${movieglu.client:}") String clientId,
                          @Value("${movieglu.api-key:}") String apiKey,
                          @Value("${movieglu.authorization:}") String authorization,
                          @Value("${movieglu.territory:XX}") String territory,
                          @Value("${movieglu.api-version:v201}") String apiVersion,
                          @Value("${movieglu.geolocation:-22.0;14.0}") String geolocation,
                          @Value("${movieglu.base-url:https://api-gate2.movieglu.com}") String baseUrl,
                          ExternalApiRetry retry, CircuitBreakerRegistry registry,
                          @Value("${cinex.external-api.movieglu.open-state-wait:5s}") Duration openStateWait) {
        this.client = clientFactory.create().mutate().baseUrl(baseUrl).build();
        this.mapper = mapper; this.clientId = clientId; this.apiKey = apiKey; this.authorization = authorization;
        this.territory = territory; this.apiVersion = apiVersion; this.geolocation = geolocation;
        this.retry = retry;
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowSize(10).minimumNumberOfCalls(5).failureRateThreshold(50)
                .waitDurationInOpenState(openStateWait).permittedNumberOfCallsInHalfOpenState(1)
                .recordException(ExternalApiRetry::isRetryable)
                .ignoreException(ExternalApiRetry::isIgnoredForCircuitBreaker).build();
        this.circuitBreaker = registry.circuitBreaker("catalogMovieGlu", config);
    }

    @RateLimiter(name = "movieGlu")
    public JsonNode get(String resource, java.util.Map<String, ?> params) {
        if (clientId.isBlank() || apiKey.isBlank() || authorization.isBlank()) return mapper.createObjectNode().put("state", "UNCONFIGURED");
        try { return circuitBreaker.executeSupplier(() -> fetch(resource, params)); }
        catch (RuntimeException failure) { return fallback(resource, params, failure); }
    }
    private JsonNode fetch(String resource, java.util.Map<String,?> params) {
        String body = retry.execute("MovieGlu", () -> client.get()
                .uri(uri -> { var b = uri.path("/" + resource + "/"); params.forEach((key, value) -> b.queryParam(key, value)); return b.build(); })
                .header("client", clientId).header("x-api-key", apiKey).header("authorization", authorization)
                .header("territory", territory).header("api-version", apiVersion).header("geolocation", geolocation)
                .header("device-datetime", DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(java.time.ZoneOffset.UTC).format(Instant.now()))
                .retrieve().body(String.class));
        try {
            if (body == null || body.isBlank()) throw new IllegalArgumentException("empty provider response");
            JsonNode response = mapper.readTree(body);
            if (response == null || response.isMissingNode() || response.isNull()) throw new IllegalArgumentException("empty provider response");
            return response;
        } catch (Exception e) { throw new RestClientException("Invalid MovieGlu response", e); }
    }

    private JsonNode fallback(String resource, java.util.Map<String, ?> params, Throwable error) {
        int status = error instanceof RestClientResponseException response ? response.getStatusCode().value() : 0;
        log.warn("MovieGlu discovery degraded ({})", ExternalApiRetry.failureCategory(error));
        String code = status == 401 || status == 403 ? "AUTH_REJECTED" : status == 429 ? "QUOTA_EXCEEDED" : "UNAVAILABLE";
        return mapper.createObjectNode().put("state", code).put("message", code.equals("AUTH_REJECTED") ? "MovieGlu rejected the configured credentials." : code.equals("QUOTA_EXCEEDED") ? "MovieGlu request quota reached." : "MovieGlu is temporarily unavailable.");
    }
}


