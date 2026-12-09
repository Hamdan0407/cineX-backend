CREATE TABLE IF NOT EXISTS search_outbox_events (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    event_type VARCHAR(255) NOT NULL,
    movie_id BIGINT NOT NULL,
    payload VARCHAR(20000) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    published_at TIMESTAMP(6) NULL,
    attempts INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP(6) NULL,
    last_error VARCHAR(1000) NULL
);
CREATE INDEX idx_search_outbox_pending ON search_outbox_events (published_at, next_attempt_at);
