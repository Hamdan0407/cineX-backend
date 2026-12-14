package com.cinex.catalog;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
class CatalogRedisTest {
 @Test void namespacedJsonCacheHitsAndExpires(){
  var factory=new LettuceConnectionFactory("localhost",6379);factory.afterPropertiesSet();factory.start();
  var redis=new StringRedisTemplate(factory);String generation=UUID.randomUUID().toString();String key="cinex:catalog:v1:"+generation+":test";
  try{var calls=new AtomicInteger();var cache=new CatalogJsonCache(redis,new SimpleMeterRegistry());
   assertEquals("[]",cache.get(generation,"test",()->{calls.incrementAndGet();return "[]";}));
   assertEquals("[]",cache.get(generation,"test",()->{calls.incrementAndGet();return "[]";}));assertEquals(1,calls.get());
   assertTrue(redis.getExpire(key)>0);redis.delete(key);assertEquals("{}",cache.get(generation,"test",()->"{}"));
  }finally{redis.delete(key);factory.destroy();}
 }
 @Test void redisFailureUsesFreshLoader(){var redis=org.mockito.Mockito.mock(StringRedisTemplate.class);org.mockito.Mockito.when(redis.opsForValue()).thenThrow(new IllegalStateException("isolated Redis failure"));assertEquals("[]",new CatalogJsonCache(redis,new SimpleMeterRegistry()).get("test","failure",()->"[]"));}
 @Test void invalidationIsScopedToCatalogGeneration(){var factory=new LettuceConnectionFactory("localhost",6379);factory.afterPropertiesSet();factory.start();var redis=new StringRedisTemplate(factory);String generation=UUID.randomUUID().toString();String key="cinex:catalog:v1:"+generation+":theatre-cities";try{var cache=new CatalogJsonCache(redis,new SimpleMeterRegistry());cache.get(generation,"theatre-cities",()->"[\"Chennai\"]");assertEquals("[\"Chennai\"]",redis.opsForValue().get(key));redis.delete(key);assertEquals("[\"Delhi\"]",cache.get(generation,"theatre-cities",()->"[\"Delhi\"]"));assertEquals("[\"Delhi\"]",redis.opsForValue().get(key));}finally{redis.delete(key);factory.destroy();}}
}
