package com.cinex.gateway;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import static org.junit.jupiter.api.Assertions.*;
@org.springframework.boot.test.context.SpringBootTest(webEnvironment=org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT)
class CatalogReadRoutesTest {
 @org.springframework.beans.factory.annotation.Autowired org.springframework.context.ConfigurableApplicationContext context;
 @Test void onlyCatalogGetRoutesMove(){
  var routes=new CatalogReadRoutes().catalogRoutes(new RouteLocatorBuilder(context),"http://localhost:8083").getRoutes().collectList().block();assertEquals(3,routes.size());
  assertMatches(routes,"/api/theatres/cities",true);assertMatches(routes,"/api/theatres",true);assertMatches(routes,"/api/movies",true);assertMatches(routes,"/api/search/movies",true);assertMatches(routes,"/api/tmdb/now_playing",true);assertMatches(routes,"/api/movieglu/films/now-showing",true);
  assertNotMatches(routes,"/api/theatres/cities",MockServerHttpRequest.post("/api/theatres/cities"));assertNotMatches(routes,"/api/shows/1/seats",MockServerHttpRequest.get("/api/shows/1/seats"));assertNotMatches(routes,"/api/bookings",MockServerHttpRequest.post("/api/bookings"));
 }
 private void assertMatches(java.util.List<org.springframework.cloud.gateway.route.Route> routes,String path,boolean get){assertMatches(routes,path,get,false);}
 private void assertMatches(java.util.List<org.springframework.cloud.gateway.route.Route> routes,String path,boolean get,boolean post){var request=get?MockServerHttpRequest.get(path):post?MockServerHttpRequest.post(path):MockServerHttpRequest.delete(path);var exchange=MockServerWebExchange.from(request);boolean matched=routes.stream().anyMatch(route->Boolean.TRUE.equals(reactor.core.publisher.Mono.from(route.getPredicate().apply(exchange)).block()));assertTrue(matched,"expected route for "+path+" GET="+get);}
 private void assertNotMatches(java.util.List<org.springframework.cloud.gateway.route.Route> routes,String path,MockServerHttpRequest.BaseBuilder<?> request){var exchange=MockServerWebExchange.from(request);boolean matched=routes.stream().anyMatch(route->Boolean.TRUE.equals(reactor.core.publisher.Mono.from(route.getPredicate().apply(exchange)).block()));assertFalse(matched,"unexpected route for "+path);}
}




