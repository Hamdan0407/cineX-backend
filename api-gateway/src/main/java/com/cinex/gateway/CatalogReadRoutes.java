package com.cinex.gateway;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
@Configuration
@ConditionalOnProperty(name="cinex.gateway.catalog.reads-enabled",havingValue="true")
class CatalogReadRoutes {
 @Bean RouteLocator catalogRoutes(RouteLocatorBuilder builder,@Value("${cinex.gateway.catalog.uri:http://localhost:8083}") String uri){
  return builder.routes()
   .route("catalog-theatre-reads",r->r.order(-10).path("/api/theatres","/api/theatres/**").and().method("GET").uri(uri))
   .route("catalog-movie-reads",r->r.order(-10).path("/api/movies","/api/movies/**","/api/search/**").and().method("GET").uri(uri))
   .route("catalog-provider-reads",r->r.order(-10).path("/api/tmdb/**","/api/movieglu/**","/api/external/bookmyshow/**").and().method("GET").uri(uri))
   .build();
 }
}
