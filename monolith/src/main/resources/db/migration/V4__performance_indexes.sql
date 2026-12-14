-- Performance indexes for hot show-inventory reads.
-- Flyway runs before Hibernate on a fresh database, so each index is guarded.
DO $$
BEGIN
    IF to_regclass('shows') IS NOT NULL THEN
        CREATE INDEX IF NOT EXISTS idx_shows_date_language ON shows (show_date, screening_language);
        CREATE INDEX IF NOT EXISTS idx_shows_movie_date ON shows (movie_id, show_date);
    END IF;
    IF to_regclass('screens') IS NOT NULL THEN
        CREATE INDEX IF NOT EXISTS idx_screens_theatre ON screens (theatre_id);
    END IF;
    IF to_regclass('theatres') IS NOT NULL THEN
        CREATE INDEX IF NOT EXISTS idx_theatres_city ON theatres (city);
    END IF;
    IF to_regclass('movies') IS NOT NULL THEN
        CREATE INDEX IF NOT EXISTS idx_movies_catalog_tmdb ON movies (catalog_active, tmdb_id);
    END IF;
END $$;
