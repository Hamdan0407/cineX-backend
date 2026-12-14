package com.cinex.catalog;
import java.time.Duration;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.data.redis.core.StringRedisTemplate;
import io.micrometer.core.instrument.MeterRegistry;
/** JSON-only discovery cache. Never call this for seats, locks, prices at checkout or bookings. */
@Component
class CatalogJsonCache {
 private final StringRedisTemplate redis; private final MeterRegistry metrics;
 CatalogJsonCache(StringRedisTemplate redis,MeterRegistry metrics){this.redis=redis;this.metrics=metrics;}
 String get(String generation,String key,Supplier<String> loader){
  String qualified="cinex:catalog:v1:"+generation+":"+key;
  try{String cached=redis.opsForValue().get(qualified);if(cached!=null){metrics.counter("cinex.catalog.cache","result","hit").increment();return cached;}}
  catch(RuntimeException e){metrics.counter("cinex.catalog.cache","result","failure").increment();}
  metrics.counter("cinex.catalog.cache","result","miss").increment();String fresh=loader.get();
  try{redis.opsForValue().set(qualified,fresh,Duration.ofMinutes(2));}catch(RuntimeException e){metrics.counter("cinex.catalog.cache","result","failure").increment();}
  return fresh;
 }
}
