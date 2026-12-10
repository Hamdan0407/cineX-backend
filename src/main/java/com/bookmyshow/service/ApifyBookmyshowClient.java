package com.bookmyshow.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;

@Component
public class ApifyBookmyshowClient {
    private final RestClient client;
    private final ObjectMapper mapper;
    private final String token;
    private final String actor;

    public ApifyBookmyshowClient(ObjectMapper mapper,
                                 @Value("${apify.api-token:}") String token,
                                 @Value("${apify.bookmyshow-actor:silentflow~bookmyshow-scraper}") String actor) {
        this.client = RestClient.builder().baseUrl("https://api.apify.com/v2").build();
        this.mapper = mapper;
        this.token = token;
        this.actor = actor;
    }

    @RateLimiter(name = "apifyBookmyshow")
    @Cacheable(value = "apifyBookmyshow", key = "#city.toLowerCase() + ':' + #showtimeDays + ':' + #maxItems", unless = "#result == null || #result.isEmpty()")
    public JsonNode fetchMoviesRaw(String city, int showtimeDays, int maxItems) {
        if (token.isBlank()) return mapper.createObjectNode().put("state", "UNCONFIGURED");
        var input = Map.of("cities", List.of(city), "categories", List.of("movies"),
                "maxItems", Math.min(Math.max(maxItems, 1), 50), "includeDetails", true,
                "showtimeDays", Math.min(Math.max(showtimeDays, 0), 7));
        try {
            String response = client.post().uri(uri -> uri.path("/actors/{actor}/run-sync-get-dataset-items").build(actor))
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON).body(mapper.writeValueAsString(input))
                    .retrieve().body(String.class);
            return mapper.readTree(response);
        } catch (Exception ex) { throw new RestClientException("Apify BookMyShow request failed", ex); }
    }
}
