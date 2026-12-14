package com.cinex.catalog;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;
class CatalogPostgresTest {
 private JdbcTemplate database(String user) {
  return new JdbcTemplate(new DriverManagerDataSource(System.getenv().getOrDefault("CATALOG_TEST_DB_URL","jdbc:postgresql://localhost:5432/cinex_catalog_phase3"),user,System.getenv().getOrDefault("CATALOG_TEST_DB_PASSWORD","")));
 }
 private CatalogRepository repository(){var properties=new com.cinex.catalog.legacy.config.CinexMediaProperties();return new CatalogRepository(database("cinex_catalog_runtime"),new com.cinex.catalog.legacy.service.CatalogTrailerEnricher(properties,new com.cinex.catalog.legacy.service.MediaDeliveryService(properties)));}
 @Test void postgresAndFlywayAreReal(){var db=database("cinex_catalog_runtime");assertTrue(db.queryForObject("select version()",String.class).contains("PostgreSQL"));assertEquals(1,db.queryForObject("select count(*) from flyway_schema_history where success",Integer.class));}
 @Test void catalogQueriesUseMigratedRows(){var repo=repository();assertFalse(repo.movies().isEmpty());var row=repo.movies().get(0);assertEquals(row,repo.movie(((Number)row.get("id")).longValue()));assertTrue(row.get("releaseDate") == null || row.get("releaseDate") instanceof java.time.LocalDate);assertFalse(repo.cities().isEmpty());}
 @Test void runtimeCannotWrite(){var db=database("cinex_catalog_runtime");assertThrows(org.springframework.dao.DataAccessException.class,()->db.update("update movies set title=title where false"));assertThrows(org.springframework.dao.DataAccessException.class,()->db.execute("create table forbidden_catalog_test(id bigint)"));}
 @Test void preservedRelationships(){var db=database("cinex_catalog_runtime");assertEquals(0,db.queryForObject("select count(*) from shows s left join movies m on s.movie_id=m.id left join screens sc on s.screen_id=sc.id where m.id is null or sc.id is null",Integer.class));}
 @Test void missingMovieIs404(){var repo=repository();var ex=assertThrows(org.springframework.web.server.ResponseStatusException.class,()->repo.movie(Long.MAX_VALUE));assertEquals(404,ex.getStatusCode().value());}
 @Test void searchTreatsWildcardsLiterally(){var repo=repository();assertTrue(repo.search("%__unlikely_catalog_title__%").isEmpty());}
}

