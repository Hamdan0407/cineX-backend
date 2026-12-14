package com.cinex.catalog;
import org.springframework.context.annotation.*;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import com.cinex.catalog.legacy.config.TmdbProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.cache.*;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import java.time.Duration;
@Configuration
@EnableConfigurationProperties({TmdbProperties.class,com.cinex.catalog.legacy.config.CinexMediaProperties.class})
class CatalogProviderConfiguration {
 @Bean org.springframework.web.client.RestClient.Builder catalogRestClientBuilder(){return org.springframework.web.client.RestClient.builder();}
 @Bean ObjectMapper legacyProviderMapper(){return new ObjectMapper();}
 @Bean CircuitBreakerRegistry providerBreakers(){return CircuitBreakerRegistry.ofDefaults();}
 @Bean CacheManager providerCacheManager(RedisConnectionFactory factory){return RedisCacheManager.builder(factory).cacheDefaults(RedisCacheConfiguration.defaultCacheConfig().prefixCacheNameWith("cinex:catalog:").serializeValuesWith(org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair.fromSerializer(new org.springframework.data.redis.serializer.StringRedisSerializer())).entryTtl(Duration.ofMinutes(5)).disableCachingNullValues()).build();}
}



