package com.cinex.catalog.legacy.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import com.cinex.catalog.legacy.config.ExternalApiRestClientFactory;
import com.cinex.catalog.legacy.config.ExternalApiRetry;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Component
public class ApifyBookmyshowClient {
    private static final Logger log = LoggerFactory.getLogger(ApifyBookmyshowClient.class);
    private final RestClient client;
    private final ObjectMapper mapper;
    private final String token;
    private final String actor;
    private final StringRedisTemplate redis;
    private final CacheManager cacheManager;
    private final long monthlyMaxListings;
    private final CircuitBreaker circuitBreaker;

    public ApifyBookmyshowClient(ObjectMapper mapper,
                                 ExternalApiRestClientFactory clientFactory,
                                 @Value("${apify.api-token:}") String token,
                                 @Value("${apify.bookmyshow-actor:silentflow~bookmyshow-scraper}") String actor,
                                 @Value("${apify.base-url:https://api.apify.com/v2}") String baseUrl,
                                 StringRedisTemplate redis,
                                 CacheManager cacheManager,
                                 @Value("${apify.monthly-max-listings:3300}") long monthlyMaxListings,
                                 CircuitBreakerRegistry circuitBreakerRegistry,
                                 @Value("${cinex.external-api.apify.open-state-wait:5s}") Duration openStateWait) {
        this.client = clientFactory.create().mutate().baseUrl(baseUrl).build();
        this.mapper = mapper;
        this.token = token;
        this.actor = actor;
        this.redis = redis;
        this.cacheManager = cacheManager;
        this.monthlyMaxListings = monthlyMaxListings;
        CircuitBreakerConfig breakerConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(10).minimumNumberOfCalls(5).failureRateThreshold(50)
                .waitDurationInOpenState(openStateWait).permittedNumberOfCallsInHalfOpenState(1)
                .recordException(ExternalApiRetry::isRetryable)
                .ignoreException(ExternalApiRetry::isIgnoredForCircuitBreaker).build();
        this.circuitBreaker = circuitBreakerRegistry.circuitBreaker("catalogApifyBookmyshow", breakerConfig);
    }

    @RateLimiter(name = "apifyBookmyshow")
    public String fetchMoviesJson(String city, int showtimeDays, int maxItems) {
        if (token.isBlank()) return mapper.createObjectNode().put("state", "UNCONFIGURED").toString();
        try { return circuitBreaker.executeSupplier(() -> fetchConfigured(city,showtimeDays,maxItems)); }
        catch(RuntimeException failure) {
            log.warn("Apify discovery degraded ({})", ExternalApiRetry.failureCategory(failure));
            return mapper.createObjectNode().put("state","UNAVAILABLE").put("message","Provider discovery is temporarily unavailable.").toString();
        }
    }
    private String fetchConfigured(String city,int showtimeDays,int maxItems) {
        int requested = Math.min(Math.max(maxItems, 1), 50);
        String cacheKey = city.trim().toLowerCase() + ":" + showtimeDays + ":" + maxItems;
        String lockKey = "cinex:catalog:apify:lock:" + cacheKey;
        String lockToken = UUID.randomUUID().toString();
        String cached = cached(cacheKey);
        if (cached != null) return cached;
        boolean acquired = Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lockKey, lockToken, java.time.Duration.ofSeconds(90)));
        if (!acquired) {
            for (int i = 0; i < 30; i++) {
                try { Thread.sleep(200); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); break; }
                cached = cached(cacheKey);
                if (cached != null) return cached;
            }
            throw new RestClientException("Another Apify request is already in progress for this city");
        }
        boolean budgetReserved = false;
        try {
            cached = cached(cacheKey);
            if (cached != null) return cached;
            if (!reserveMonthlyBudget(requested)) return mapper.createObjectNode().put("state", "MONTHLY_CAP_REACHED").put("message", "Apify monthly listing budget reached.").toString();
            budgetReserved = true;
        var input = Map.of("cities", List.of(city), "categories", List.of("movies"),
                "maxItems", requested, "includeDetails", true,
                "showtimeDays", Math.min(Math.max(showtimeDays, 0), 7));
            String response = client.post().uri(uri -> uri.path("/actors/{actor}/run-sync-get-dataset-items").build(actor))
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON).body(mapper.writeValueAsString(input))
                    .retrieve().body(String.class);
            JsonNode dataset = mapper.readTree(response);
            if (dataset == null || !dataset.isArray()) throw new IllegalArgumentException("Apify response must be a JSON array");
            budgetReserved = false;
            cache().put(cacheKey, response);
            return response;
        } catch (RestClientException ex) {
            refundBudgetIfNeeded(budgetReserved, requested);
            throw ex;
        } catch (Exception ex) {
            refundBudgetIfNeeded(budgetReserved, requested);
            throw new RestClientException("Apify BookMyShow request failed", ex);
        }
        finally {
            try {
                redis.execute(new DefaultRedisScript<>(
                        "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
                        Long.class), java.util.List.of(lockKey), lockToken);
            } catch (RuntimeException releaseFailure) {
                log.warn("Apify discovery lock cleanup failed ({})", releaseFailure.getClass().getSimpleName());
            }
        }
    }

    private void refundBudgetIfNeeded(boolean reserved, int requested) {
        if (!reserved) return;
        try {
            redis.opsForValue().increment("cinex:catalog:apify:budget:" + java.time.YearMonth.now(), -requested);
        } catch (RuntimeException refundFailure) {
            log.warn("Apify discovery budget refund failed ({})", refundFailure.getClass().getSimpleName());
        }
    }

    private String cached(String key) {
        Cache cache = cache();
        if (cache == null) return null;
        Cache.ValueWrapper value = cache.get(key);
        if (value == null) return null;
        if (!(value.get() instanceof String s)) { cache.evict(key); return null; }
        try {
            JsonNode json = mapper.readTree(s);
            if (json == null || !json.isArray()) { cache.evict(key); return null; }
            return s;
        } catch (Exception ex) {
            cache.evict(key);
            return null;
        }
    }

    private Cache cache() { return cacheManager.getCache("apifyBookmyshowV3"); }

    private boolean reserveMonthlyBudget(int listings) {
        String key = "cinex:catalog:apify:budget:" + java.time.YearMonth.now();
        Long next = redis.opsForValue().increment(key, listings);
        if (next != null && next == listings) redis.expire(key, java.time.Duration.ofDays(40));
        if (next != null && next > monthlyMaxListings) {
            redis.opsForValue().increment(key, -listings);
            return false;
        }
        return true;
    }
}


