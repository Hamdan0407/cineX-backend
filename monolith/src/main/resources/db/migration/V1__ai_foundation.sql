-- AI & Infrastructure Foundation (Phase 1)
-- Embeddings use PostgreSQL arrays so this migration works on standard
-- PostgreSQL installations. A pgvector-specific migration can be added when
-- the extension is explicitly provisioned.

-- 1. Recommendation Engine tables
CREATE TABLE IF NOT EXISTS user_interactions (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT,
    movie_id BIGINT,
    tmdb_id BIGINT,
    event_type VARCHAR(40) NOT NULL,
    weight INTEGER NOT NULL DEFAULT 1,
    city VARCHAR(80),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_user_interactions_user ON user_interactions(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_user_interactions_tmdb ON user_interactions(tmdb_id);

CREATE TABLE IF NOT EXISTS user_preferences (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL UNIQUE,
    preferred_genres JSONB NOT NULL DEFAULT '{}'::jsonb,
    preferred_languages JSONB NOT NULL DEFAULT '{}'::jsonb,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS movie_embeddings (
    id BIGSERIAL PRIMARY KEY,
    movie_id BIGINT,
    tmdb_id BIGINT NOT NULL UNIQUE,
    embedding DOUBLE PRECISION[] NOT NULL,
    metadata_hash VARCHAR(64),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS user_recommendations (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    tmdb_id BIGINT NOT NULL,
    score DOUBLE PRECISION NOT NULL,
    strategy VARCHAR(40) NOT NULL,
    generated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, tmdb_id)
);

CREATE TABLE IF NOT EXISTS recommendation_feedback (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL,
    tmdb_id BIGINT NOT NULL,
    feedback_type VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- 2. RAG Booking Assistant tables
CREATE TABLE IF NOT EXISTS ai_conversations (
    id UUID PRIMARY KEY,
    user_id BIGINT,
    title VARCHAR(200),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS ai_messages (
    id BIGSERIAL PRIMARY KEY,
    conversation_id UUID NOT NULL REFERENCES ai_conversations(id) ON DELETE CASCADE,
    role VARCHAR(20) NOT NULL,
    content TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_ai_messages_conv ON ai_messages(conversation_id, created_at ASC);

CREATE TABLE IF NOT EXISTS ai_knowledge_documents (
    id BIGSERIAL PRIMARY KEY,
    doc_type VARCHAR(50) NOT NULL,
    source_id VARCHAR(120),
    content TEXT NOT NULL,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    embedding DOUBLE PRECISION[] NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS ai_tool_execution_logs (
    id BIGSERIAL PRIMARY KEY,
    conversation_id UUID,
    tool_name VARCHAR(80) NOT NULL,
    arguments JSONB,
    status VARCHAR(30) NOT NULL,
    latency_ms INTEGER,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS ai_feedback (
    id BIGSERIAL PRIMARY KEY,
    conversation_id UUID NOT NULL,
    message_id BIGINT,
    rating INTEGER NOT NULL,
    comment TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- 3. Demand Prediction tables
CREATE TABLE IF NOT EXISTS show_booking_snapshots (
    id BIGSERIAL PRIMARY KEY,
    show_id BIGINT NOT NULL,
    hours_before_show INTEGER NOT NULL,
    booked_seats INTEGER NOT NULL,
    total_seats INTEGER NOT NULL,
    captured_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS demand_predictions (
    id BIGSERIAL PRIMARY KEY,
    show_id BIGINT NOT NULL,
    predicted_tickets_sold INTEGER NOT NULL,
    predicted_occupancy DOUBLE PRECISION NOT NULL,
    demand_level VARCHAR(20) NOT NULL,
    model_version VARCHAR(40) NOT NULL,
    predicted_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS ml_model_versions (
    id BIGSERIAL PRIMARY KEY,
    model_name VARCHAR(80) NOT NULL,
    version VARCHAR(40) NOT NULL UNIQUE,
    mae DOUBLE PRECISION,
    rmse DOUBLE PRECISION,
    wape DOUBLE PRECISION,
    is_active BOOLEAN NOT NULL DEFAULT FALSE,
    trained_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS prediction_evaluations (
    id BIGSERIAL PRIMARY KEY,
    show_id BIGINT NOT NULL,
    model_version VARCHAR(40) NOT NULL,
    predicted_tickets INTEGER NOT NULL,
    actual_tickets INTEGER NOT NULL,
    absolute_error INTEGER NOT NULL,
    evaluated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS holiday_calendar (
    id BIGSERIAL PRIMARY KEY,
    holiday_date DATE NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    region VARCHAR(40) NOT NULL DEFAULT 'IN'
);

-- 4. Transactional Outbox for RabbitMQ
CREATE TABLE IF NOT EXISTS outbox_events (
    id UUID PRIMARY KEY,
    aggregate_type VARCHAR(60) NOT NULL,
    aggregate_id VARCHAR(80) NOT NULL,
    event_type VARCHAR(80) NOT NULL,
    payload JSONB NOT NULL,
    published BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    published_at TIMESTAMP WITH TIME ZONE
);
CREATE INDEX IF NOT EXISTS idx_outbox_unpublished ON outbox_events(published, created_at ASC) WHERE published = FALSE;
