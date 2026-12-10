package com.bookmyshow.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.redis.core.StringRedisTemplate;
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
    private final StringRedisTemplate redis;
    private final long monthlyMaxListings;

    public ApifyBookmyshowClient(ObjectMapper mapper,
                                 @Value("${apify.api-token:}") String token,
                                 @Value("${apify.bookmyshow-actor:silentflow~bookmyshow-scraper}") String actor,
                                 StringRedisTemplate redis,
                                 @Value("${apify.monthly-max-listings:3300}") long monthlyMaxListings) {
        this.client = RestClient.builder().baseUrl("https://api.apify.com/v2").build();
        this.mapper = mapper;
        this.token = token;
        this.actor = actor;
        this.redis = redis;
        this.monthlyMaxListings = monthlyMaxListings;
    }

    @RateLimiter(name = "apifyBookmyshow")
    @Cacheable(value = "apifyBookmyshowV2", key = "#city.toLowerCase() + ':' + #showtimeDays + ':' + #maxItems", unless = "#result == null || #result.isBlank()")
    public String fetchMoviesJson(String city, int showtimeDays, int maxItems) {
        if (token.isBlank()) return mapper.createObjectNode().put("state", "UNCONFIGURED").toString();
        int requested = Math.min(Math.max(maxItems, 1), 50);
        if (!reserveMonthlyBudget(requested)) return mapper.createObjectNode().put("state", "MONTHLY_CAP_REACHED").put("message", "Apify monthly listing budget reached.").toString();
        var input = Map.of("cities", List.of(city), "categories", List.of("movies"),
                "maxItems", requested, "includeDetails", true,
                "showtimeDays", Math.min(Math.max(showtimeDays, 0), 7));
        try {
            String response = client.post().uri(uri -> uri.path("/actors/{actor}/run-sync-get-dataset-items").build(actor))
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON).body(mapper.writeValueAsString(input))
                    .retrieve().body(String.class);
            mapper.readTree(response);
            return response;
        } catch (Exception ex) { throw new RestClientException("Apify BookMyShow request failed", ex); }
    }

    private boolean reserveMonthlyBudget(int listings) {
        String key = "cinex:apify:budget:" + java.time.YearMonth.now();
        Long next = redis.opsForValue().increment(key, listings);
        if (next != null && next == listings) redis.expire(key, java.time.Duration.ofDays(40));
        if (next != null && next > monthlyMaxListings) {
            redis.opsForValue().increment(key, -listings);
            return false;
        }
        return true;
    }
}
