-- Query-shape indexes used by city/date bookable inventory reads.
DO $$
BEGIN
  IF to_regclass('public.theatres') IS NOT NULL THEN
    CREATE INDEX IF NOT EXISTS idx_theatres_city_lower ON theatres (lower(city));
  END IF;
  IF to_regclass('public.shows') IS NOT NULL THEN
    CREATE INDEX IF NOT EXISTS idx_shows_date_screen ON shows (show_date, screen_id);
    CREATE INDEX IF NOT EXISTS idx_shows_date_movie ON shows (show_date, movie_id);
  END IF;
END $$;
