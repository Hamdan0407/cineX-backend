package com.cinex.catalog.legacy.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import com.cinex.catalog.legacy.config.ExternalApiRestClientFactory;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

@Component
public class MovieGluClient {
    private final io.github.resilience4j.circuitbreaker.CircuitBreaker breaker=io.github.resilience4j.circuitbreaker.CircuitBreaker.ofDefaults("catalogMovieGlu");
    private final RestClient client;
    private final ObjectMapper mapper;
    private final String clientId, apiKey, authorization, territory, apiVersion, geolocation;

    public MovieGluClient(ObjectMapper mapper, ExternalApiRestClientFactory clientFactory,
                          @Value("${movieglu.client:}") String clientId,
                          @Value("${movieglu.api-key:}") String apiKey,
                          @Value("${movieglu.authorization:}") String authorization,
                          @Value("${movieglu.territory:XX}") String territory,
                          @Value("${movieglu.api-version:v201}") String apiVersion,
                          @Value("${movieglu.geolocation:-22.0;14.0}") String geolocation) {
        this.client = clientFactory.create().mutate().baseUrl("https://api-gate2.movieglu.com").build();
        this.mapper = mapper; this.clientId = clientId; this.apiKey = apiKey; this.authorization = authorization;
        this.territory = territory; this.apiVersion = apiVersion; this.geolocation = geolocation;
    }

    @RateLimiter(name = "movieGlu")
    @CircuitBreaker(name = "movieGlu", fallbackMethod = "fallback")
    public JsonNode get(String resource, java.util.Map<String, ?> params) {
        if (clientId.isBlank() || apiKey.isBlank() || authorization.isBlank()) return mapper.createObjectNode().put("state", "UNCONFIGURED");
        try { return breaker.executeSupplier(() -> fetch(resource,params)); } catch(RuntimeException failure) { return fallback(resource,params,failure); }
    }
    private JsonNode fetch(String resource, java.util.Map<String,?> params) {
        String body = client.get().uri(uri -> { var b = uri.path("/" + resource + "/"); params.forEach((k,v) -> b.queryParam(k,v)); return b.build(); })
                .header("client", clientId).header("x-api-key", apiKey).header("authorization", authorization)
                .header("territory", territory).header("api-version", apiVersion).header("geolocation", geolocation)
                .header("device-datetime", DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(java.time.ZoneOffset.UTC).format(Instant.now()))
                .retrieve().onStatus(HttpStatusCode::isError, (req,res) -> { throw new RestClientException("MovieGlu request failed: " + res.getStatusCode() + " MG-message=" + res.getHeaders().getFirst("MG-message")); })
                .body(String.class);
        try { return mapper.readTree(body); } catch (Exception e) { throw new RestClientException("Invalid MovieGlu response", e); }
    }

    private JsonNode fallback(String resource, java.util.Map<String, ?> params, Throwable error) {
        String detail = error.getMessage() == null ? "Network or provider error" : error.getMessage();
        String code = detail.matches(".*(401|403).*" ) ? "AUTH_REJECTED" : detail.contains("429") ? "QUOTA_EXCEEDED" : "UNAVAILABLE";
        return mapper.createObjectNode().put("state", code).put("message", code.equals("AUTH_REJECTED") ? "MovieGlu rejected the configured credentials." : code.equals("QUOTA_EXCEEDED") ? "MovieGlu request quota reached." : "MovieGlu is temporarily unavailable.");
    }
}


