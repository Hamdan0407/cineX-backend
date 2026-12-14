package com.cinex.catalog;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@org.springframework.test.context.TestPropertySource(properties={"spring.datasource.url=${CATALOG_DB_URL:jdbc:postgresql://localhost:5432/cinex_catalog_phase3}","spring.datasource.username=${CATALOG_DB_USER:cinex_catalog_runtime}","spring.datasource.password=${CATALOG_DB_PASSWORD:}","spring.flyway.url=${CATALOG_DB_URL:jdbc:postgresql://localhost:5432/cinex_catalog_phase3}","spring.flyway.user=${CATALOG_MIGRATION_USER:cinex_catalog_owner}","spring.flyway.password=${CATALOG_MIGRATION_PASSWORD:}","tmdb.api-key="})
class CatalogSecurityIntegrationTest {
 @Autowired MockMvc mvc;
 @LocalServerPort int port;
 @Test void discoveryReadsArePublic() throws Exception {mvc.perform(get("/api/theatres/cities")).andExpect(status().isOk());mvc.perform(get("/api/movies")).andExpect(status().isOk());mvc.perform(get("/api/movieglu/films/now-showing")).andExpect(status().isOk());mvc.perform(get("/api/tmdb/now_playing")).andExpect(status().isServiceUnavailable());mvc.perform(get("/api/external/bookmyshow/movies").param("city","Chennai")).andExpect(status().isOk());}
 @Test void tmdbProviderFailureKeepsItsHttpStatusOverRealHttp() throws Exception {
  var client = java.net.http.HttpClient.newHttpClient();
  var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + port + "/api/tmdb/now_playing")).GET().build();
  var response = client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
  org.junit.jupiter.api.Assertions.assertEquals(503, response.statusCode(), response.body());

  var errorPageRequest = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + port + "/error")).GET().build();
  var errorPageResponse = client.send(errorPageRequest, java.net.http.HttpResponse.BodyHandlers.ofString());
  org.junit.jupiter.api.Assertions.assertEquals(401, errorPageResponse.statusCode(), errorPageResponse.body());
 }
 @Test void mutationsAreDeniedAndPrometheusIsProtected() throws Exception {mvc.perform(post("/api/theatres")).andExpect(status().isUnauthorized());mvc.perform(get("/api/admin/search/status")).andExpect(status().isUnauthorized());mvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());}
}
