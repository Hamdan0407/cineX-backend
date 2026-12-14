package com.cinex.catalog;

import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Optional relevance search. PostgreSQL is authoritative and remains the fallback. */
@Service
class CatalogSearchService {
 private final CatalogRepository repository; private final ObjectMapper json; private final boolean enabled; private final String alias; private final RestClient client;
 CatalogSearchService(CatalogRepository repository,ObjectMapper json,@Value("${catalog.search.opensearch.enabled:false}") boolean enabled,@Value("${catalog.search.opensearch.url:http://localhost:9200}") String url,@Value("${catalog.search.opensearch.index-alias:cinex-movies}") String alias,@Value("${catalog.search.opensearch.username:}") String username,@Value("${catalog.search.opensearch.password:}") String password){
  this.repository=repository;this.json=json;this.enabled=enabled;this.alias=alias;var b=RestClient.builder().baseUrl(url);if(!username.isBlank())b.defaultHeaders(h->h.setBasicAuth(username,password));this.client=b.build();
 }
 List<Map<String,Object>> search(String query,String genre,String language,int page,int size){
  int p=Math.max(page,0),s=Math.max(1,Math.min(size,50));
  if(enabled&&query!=null&&!query.isBlank())try{
   Map<String,Object> mm=Map.of("query",query,"fields",List.of("title^5","description","genre","language","cast"),"fuzziness","AUTO");
   Map<String,Object> body=Map.of("from",p*s,"size",s,"query",Map.of("multi_match",mm));
   String response=client.post().uri("/{index}/_search",alias).body(json.writeValueAsString(body)).retrieve().body(String.class);
   JsonNode hits=json.readTree(response).path("hits").path("hits");List<Long> ids=new ArrayList<>();for(JsonNode hit:hits){long id=hit.path("_source").path("id").asLong(hit.path("_id").asLong());if(id>0)ids.add(id);}
   Map<Long,Map<String,Object>> byId=new HashMap<>();for(var movie:repository.moviesByIds(ids))byId.put(((Number)movie.get("id")).longValue(),movie);
   List<Map<String,Object>> result=ids.stream().distinct().map(byId::get).filter(Objects::nonNull).filter(m->matches(m,genre,language)).toList();if(!result.isEmpty())return result;
  }catch(Exception ignored){/* fall through to PostgreSQL */}
  return repository.search(query==null?"":query,genre,language).stream().skip((long)p*s).limit(s).toList();
 }
 Map<String,Object> status(){return Map.of("enabled",enabled,"alias",alias,"postgresFallback",true);}
 private boolean matches(Map<String,Object> m,String genre,String language){return (genre==null||genre.isBlank()||String.valueOf(m.get("genre")).toLowerCase(Locale.ROOT).contains(genre.toLowerCase(Locale.ROOT)))&&(language==null||language.isBlank()||String.valueOf(m.get("language")).toLowerCase(Locale.ROOT).contains(language.toLowerCase(Locale.ROOT)));}
}
