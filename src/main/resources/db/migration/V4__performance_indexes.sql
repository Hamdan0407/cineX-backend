-- Supports the hot show-inventory reads used by city browsing and booking.
CREATE INDEX IF NOT EXISTS idx_shows_date_language
    ON shows (show_date, screening_language);

CREATE INDEX IF NOT EXISTS idx_shows_movie_date
    ON shows (movie_id, show_date);

CREATE INDEX IF NOT EXISTS idx_screens_theatre
    ON screens (theatre_id);

CREATE INDEX IF NOT EXISTS idx_theatres_city
    ON theatres (city);

CREATE INDEX IF NOT EXISTS idx_movies_catalog_tmdb
    ON movies (catalog_active, tmdb_id);
