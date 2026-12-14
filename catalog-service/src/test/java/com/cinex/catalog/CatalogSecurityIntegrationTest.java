package com.cinex.catalog;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@org.springframework.test.context.TestPropertySource(properties={"spring.datasource.url=${CATALOG_DB_URL:jdbc:postgresql://localhost:5432/cinex_catalog_phase3}","spring.datasource.username=${CATALOG_DB_USER:cinex_catalog_runtime}","spring.datasource.password=${CATALOG_DB_PASSWORD:}","spring.flyway.url=${CATALOG_DB_URL:jdbc:postgresql://localhost:5432/cinex_catalog_phase3}","spring.flyway.user=${CATALOG_MIGRATION_USER:cinex_catalog_owner}","spring.flyway.password=${CATALOG_MIGRATION_PASSWORD:}"})
class CatalogSecurityIntegrationTest {
 @Autowired MockMvc mvc;
 @Test void discoveryReadsArePublic() throws Exception {mvc.perform(get("/api/theatres/cities")).andExpect(status().isOk());mvc.perform(get("/api/movies")).andExpect(status().isOk());mvc.perform(get("/api/movieglu/films/now-showing")).andExpect(status().isOk());mvc.perform(get("/api/tmdb/now_playing")).andExpect(status().isServiceUnavailable());mvc.perform(get("/api/external/bookmyshow/movies").param("city","Chennai")).andExpect(status().isOk());}
 @Test void mutationsAreDeniedAndPrometheusIsProtected() throws Exception {mvc.perform(post("/api/theatres")).andExpect(status().isUnauthorized());mvc.perform(get("/api/admin/search/status")).andExpect(status().isUnauthorized());mvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());}
}
