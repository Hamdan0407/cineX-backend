package com.bookmyshow.initializer;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Ensures newer columns exist on databases created before catalog-active filtering.
 */
@Component
@Order(0)
@RequiredArgsConstructor
@Slf4j
public class DatabaseSchemaPatch {

    private final JdbcTemplate jdbcTemplate;

    @PostConstruct
    public void applyPatches() {
        try {
            jdbcTemplate.execute(
                    "ALTER TABLE movies ADD COLUMN IF NOT EXISTS catalog_active BOOLEAN DEFAULT FALSE");
            jdbcTemplate.execute(
                    "UPDATE movies SET catalog_active = FALSE WHERE catalog_active IS NULL");
            log.info("Verified movies.catalog_active column");
        } catch (Exception ex) {
            log.warn("Could not patch movies.catalog_active column: {}", ex.getMessage());
        }
        patchSeatLayoutColumns();
        patchScreenLayoutColumns();
        patchPerformanceIndexes();
    }

    private void patchSeatLayoutColumns() {
        try {
            jdbcTemplate.execute("ALTER TABLE seats ADD COLUMN IF NOT EXISTS row_label VARCHAR(8)");
            jdbcTemplate.execute("ALTER TABLE seats ADD COLUMN IF NOT EXISTS row_index INTEGER");
            jdbcTemplate.execute("ALTER TABLE seats ADD COLUMN IF NOT EXISTS column_index INTEGER");
            jdbcTemplate.execute("ALTER TABLE seats ADD COLUMN IF NOT EXISTS wheelchair_accessible BOOLEAN DEFAULT FALSE");
            log.info("Verified seats layout columns");
        } catch (Exception ex) {
            log.warn("Could not patch seats layout columns: {}", ex.getMessage());
        }
    }

    private void patchScreenLayoutColumns() {
        try {
            jdbcTemplate.execute("ALTER TABLE screens ADD COLUMN IF NOT EXISTS layout_profile VARCHAR(64)");
            log.info("Verified screens.layout_profile column");
        } catch (Exception ex) {
            log.warn("Could not patch screens.layout_profile column: {}", ex.getMessage());
        }
    }

    private void patchPerformanceIndexes() {
        String[] indexes = {
                "CREATE INDEX IF NOT EXISTS idx_shows_date_language ON shows (show_date, screening_language)",
                "CREATE INDEX IF NOT EXISTS idx_shows_movie_date ON shows (movie_id, show_date)",
                "CREATE INDEX IF NOT EXISTS idx_screens_theatre ON screens (theatre_id)",
                "CREATE INDEX IF NOT EXISTS idx_theatres_city ON theatres (city)",
                "CREATE INDEX IF NOT EXISTS idx_theatres_city_lower ON theatres (lower(city))",
                "CREATE INDEX IF NOT EXISTS idx_shows_date_screen ON shows (show_date, screen_id)",
                "CREATE INDEX IF NOT EXISTS idx_shows_date_movie ON shows (show_date, movie_id)",
                "CREATE INDEX IF NOT EXISTS idx_movies_catalog_tmdb ON movies (catalog_active, tmdb_id)"
        };
        int verified = 0;
        for (String index : indexes) {
            try {
                jdbcTemplate.execute(index);
                verified++;
            } catch (Exception ex) {
                // H2 does not support every PostgreSQL expression index; continue
                // verifying the portable indexes instead of aborting the loop.
                log.debug("Performance index unavailable for current database: {} ({})", index, ex.getMessage());
            }
        }
        log.info("Verified {} CineX performance indexes", verified);
    }
}
