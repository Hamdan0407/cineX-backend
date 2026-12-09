# CineX OpenSearch integration

PostgreSQL remains the source of truth. OpenSearch is an optional read/indexing acceleration layer; when it is disabled or unavailable, `/api/search/*` transparently uses the existing PostgreSQL movie catalogue.

## Local setup

OpenSearch is not required for normal local development:

```properties
OPENSEARCH_ENABLED=false
```

To enable it, run an OpenSearch 2.x node (or use a managed OpenSearch endpoint) and configure environment variables without committing credentials:

```text
OPENSEARCH_ENABLED=true
OPENSEARCH_URL=https://search.example.com:9200
OPENSEARCH_USERNAME=...
OPENSEARCH_PASSWORD=...
OPENSEARCH_MOVIE_INDEX=cinex-movies
```

The admin endpoint provisions the versioned `cinex-movies-v1` index and the `cinex-movies` alias, then indexes active PostgreSQL movies:

```text
POST /api/admin/search/reindex
GET  /api/admin/search/status
```

Both admin endpoints require `ROLE_ADMIN`.

## Public API

```text
GET /api/search/movies?q=interstelar&genre=Science%20Fiction&language=en&page=0&size=20
GET /api/search/autocomplete?q=inter
GET /api/search/suggestions?q=interstellar
GET /api/search/trending?limit=10
```

The OpenSearch query uses multi-field fuzzy matching, title boosting, filters, and highlighting. The fallback searches title, description, genre, language, and cast in PostgreSQL.

## Current boundary

The first integration phase intentionally keeps booking/payment independent of OpenSearch. CRUD/TMDB indexing events, transactional outbox delivery, RabbitMQ retry/DLQ processing, TLS certificate pinning, and zero-downtime alias rotation should be added as a separate deployment phase after the OpenSearch cluster and operational credentials are available.
