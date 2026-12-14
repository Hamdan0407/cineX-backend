package com.cinex.catalog;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
@RestController
class CatalogController {
 private final CatalogRepository repository; private final CatalogJsonCache cache;private final tools.jackson.databind.ObjectMapper json;private final com.cinex.catalog.legacy.service.GoogleTheatreDiscoveryService discovery;private final CatalogSearchService searchService;
 CatalogController(CatalogRepository repository,CatalogJsonCache cache,tools.jackson.databind.ObjectMapper json,com.cinex.catalog.legacy.service.GoogleTheatreDiscoveryService discovery,CatalogSearchService searchService){this.repository=repository;this.cache=cache;this.json=json;this.discovery=discovery;this.searchService=searchService;}
 @GetMapping("/api/movies") List<Map<String,Object>> movies(){return repository.movies();}
 @GetMapping("/api/movies/{id:\\d+}") Map<String,Object> movie(@PathVariable long id){return repository.movie(id);}
 @GetMapping("/api/movies/by-tmdb/{id}") Map<String,Object> tmdb(@PathVariable long id){return repository.tmdb(id);}
 @GetMapping("/api/movies/search") List<Map<String,Object>> search(@RequestParam String title,@RequestParam(required=false) String genre,@RequestParam(required=false) String language,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size){if(title.length()>200)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Search must be at most 200 characters");return searchService.search(title,genre,language,page,size);}
 @GetMapping("/api/search/movies") List<Map<String,Object>> searchMovies(@RequestParam String query,@RequestParam(required=false) String genre,@RequestParam(required=false) String language,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return searchService.search(query,genre,language,page,size);}
 @GetMapping("/api/search/autocomplete") List<String> autocomplete(@RequestParam String query){return searchService.search(query,null,null,0,8).stream().map(m->String.valueOf(m.get("title"))).toList();}
 @GetMapping("/api/search/trending") List<Map<String,Object>> trending(@RequestParam(defaultValue="10") int limit){return repository.movies().stream().limit(Math.max(1,Math.min(limit,50))).toList();}
 @GetMapping("/api/admin/search/status") Map<String,Object> searchStatus(){return searchService.status();}
 @GetMapping(value="/api/theatres/cities",produces="application/json") String cities(){return cache.get(repository.generation(),"theatre-cities",()->json.writeValueAsString(repository.cities()));}
 @GetMapping("/api/theatres") Object allTheatres(@RequestParam(required=false) String city,@RequestParam(defaultValue="20") int pageSize,@RequestParam(required=false) String pageToken){return city!=null&&!city.isBlank()?discovery.find(city,pageSize,pageToken):repository.allTheatres();}
 @GetMapping("/api/theatres/city/{city}") List<Map<String,Object>> theatres(@PathVariable String city){return repository.theatres(city);}
 @GetMapping("/api/theatres/{id:\\d+}") Map<String,Object> theatre(@PathVariable long id){return repository.theatre(id);}
}

