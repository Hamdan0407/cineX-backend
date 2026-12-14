package com.cinex.catalog.legacy.service;
import java.util.Map;
import org.springframework.stereotype.Component;
import com.cinex.catalog.legacy.config.CinexMediaProperties;
@Component
public class CatalogTrailerEnricher {
 private final CinexMediaProperties properties;private final MediaDeliveryService media;
 public CatalogTrailerEnricher(CinexMediaProperties properties,MediaDeliveryService media){this.properties=properties;this.media=media;}
 public Map<String,Object> enrich(Map<String,Object> movie){
  Object stored=movie.get("trailerUrl");String reference=stored==null?null:stored.toString();
  if(reference==null||reference.isBlank()){Object id=movie.get("tmdbId");reference=id==null?null:properties.getTrailerMappings().get(((Number)id).longValue());}
  String key=MediaDeliveryService.normalizeObjectKey(reference);String url=media.resolveDeliveryUrl(key);
  movie.put("trailerObjectKey",url==null?null:key);movie.put("trailerPlaybackUrl",url);return movie;
 }
}
