# Catalog Service — current implementation boundary

Catalog runs independently on 8083 using the Boot 4.1.3 reactor parent. JDBC queries use an isolated PostgreSQL read model; identifiers and catalog columns are copied from the isolated monolith database. No cross-service JPA relationships exist. Booking/seat locks/payments remain in the monolith.

Implemented database reads: `/api/movies`, `/api/movies/{id}`, `/api/movies/by-tmdb/{id}`, `/api/movies/search?title=`, `/api/theatres/{id}`, `/api/theatres/city/{city}`, `/api/theatres/cities`. TMDB and Apify read controllers are copied into Catalog with the existing provider clients, but their external-service response parity has not been demonstrated without consuming live API quotas. Google Places and MovieGlu clients are present without a complete Catalog HTTP surface.

All writes and internal/administrative requests are denied. No identity header grants access. Clerk administrative integration remains pending; denying writes does not constitute completed administration extraction.

Gateway defaults remain on the monolith. Only theatre cities/city reads can be switched explicitly. Trailer fields are enriched through the migrated media mapping logic, but a complete movie response comparison is still required before routing movie reads.

The runtime role has SELECT only; Flyway uses the separate owner role. Current local verification uses PostgreSQL local trust authentication and empty passwords, which is not a production credential setup. Set distinct passwords through environment variables before deployment. The existing `cinex_catalog` database was discovered with previous catalog tables and is not used by this implementation; fresh verification is confined to `cinex_catalog_phase3`.

The Redis discovery cache is namespaced under `cinex:catalog:` and uses bounded TTL. Google Places failure behavior has a focused test; MovieGlu and Apify failure handling were migrated but need independent contract and policy tests. OpenSearch indexing/fallback, DTO completeness, trace propagation, full gateway parity and catalog administration remain gates before Phase 3 can close. Catalog reads are never authoritative for booking, seat availability or payment.
