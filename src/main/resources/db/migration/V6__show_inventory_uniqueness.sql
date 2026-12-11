-- Prevent duplicate CineX-managed schedules when provisioning races.
-- Repoint historical bookings before removing duplicate schedule rows. This
-- preserves booking identity while making the schedule key deterministic.
CREATE TEMP TABLE cinex_show_duplicate_map AS
SELECT duplicate_id, MIN(keep_id) AS keep_id
FROM (
    SELECT s.id AS duplicate_id,
           MIN(s.id) OVER (PARTITION BY movie_id, screen_id, show_date, show_time, screening_language) AS keep_id,
           ROW_NUMBER() OVER (PARTITION BY movie_id, screen_id, show_date, show_time, screening_language ORDER BY s.id) AS row_number
    FROM shows s
) ranked
WHERE row_number > 1
GROUP BY duplicate_id;

UPDATE booking b
SET show_id = m.keep_id
FROM cinex_show_duplicate_map m
WHERE b.show_id = m.duplicate_id;

DELETE FROM shows s
USING cinex_show_duplicate_map m
WHERE s.id = m.duplicate_id;

DROP TABLE cinex_show_duplicate_map;

CREATE UNIQUE INDEX IF NOT EXISTS ux_shows_inventory_identity
    ON shows (movie_id, screen_id, show_date, show_time, screening_language);
