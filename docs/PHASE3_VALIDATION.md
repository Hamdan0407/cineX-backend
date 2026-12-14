# Phase 3 validation record — NOT ACCEPTED

Date: 2026-12-14. Branch: `microservices-migration`. Starting commit: `e73280acaa42dee573838da53b25c2f608e3602f`. Production data, paid infrastructure, Docker, and production deployment were not used.

## Service and data evidence

- Catalog Service packages and runs independently on port 8083 (Spring Boot 4.1.3, Java 22 local runtime; project targets Java 17). Health returned `UP` after build/restart.
- Isolated PostgreSQL 18.1 database: `cinex_catalog_phase3`; Flyway V1 validates and is current. Runtime role is SELECT-only; migration owner is distinct. Local PostgreSQL uses trust authentication, so this does not demonstrate deployment credential isolation.
- Snapshot migration script is limited to local `cinex_phase2_test` → `cinex_catalog_phase3`. Repeatable-read read-only export and transactional import preserve IDs and checked relationships. Source/target counts and selected-column MD5 checksums match: movies 206 (`701f90b31e2767ede3dfd53f49b311c6`), theatres 62 (`58602b6f3fb1d70ee1ff3dcb1892a2f9`), screens 128 (`522a468b2e91773b0c0ea58fe179bc2c`), shows 4,200 (`271de3c9ceeec346e4d980784a400bce`). A rerun after local monolith startup again matched all four checksums.
- Catalog reads database state only for its imported snapshot. Show rows are not returned as generated bookable inventory. Booking and seat confirmation remain with monolith database/Redis.

## API parity and providers

- Live local body comparisons matched exactly for `/api/theatres/cities`, `/api/theatres/city/{city}` (Chennai, Delhi NCR, Mumbai), `/api/theatres/{id}`, `/api/movies`, `/api/movies/{id}`, `/api/movies/by-tmdb/{id}`, and `/api/movies/search?title=Jawan`. A discovered `releaseDate` UTC timestamp mismatch was fixed to return the monolith’s date representation.
- Provider controllers/clients exist for TMDB, MovieGlu, Apify and Google Places discovery. Public GET access matches monolith policy; local probes returned 200 for unconfigured MovieGlu/Apify response paths. TMDB direct execution returned 401 during one live probe despite matcher declarations; MockMvc declares the expected unavailable-provider response (503). Treat this as an unresolved direct-runtime/public TMDB access mismatch. TMDB, MovieGlu and Apify live provider response parity was not exercised because no authorized credentials were used. Google Places resilience test uses a provider mock; no quota-bearing live call was made.
- Movie search has optional OpenSearch REST lookup and PostgreSQL fallback. Three tests cover disabled index, unreachable index fallback, and status contract. OpenSearch was not listening on local port 9200; index creation, indexing/outbox consumption and live ranked parity remain unverified. Search outbox table is present but no Catalog publisher/synchronizer is implemented.
- Catalog does not expose administrative mutations. Unauthenticated mutation, admin search status and Prometheus requests return 401; public discovery returns 200. Clerk JWT validation checks issuer, subject, optional audience and authorized party when configured. No Clerk signing keys/test token were available to validate a successful admin identity; admin read stays protected, all writes are denied.

## Cache, gateway, booking, and observability

- Native Memurai/Redis on port 6379 was used by Catalog cache tests. Three tests cover namespace/TTL, scoped invalidation/refetch and Redis failure returning fresh loader data. Cache applies only to catalog city discovery; no booking inventory/seat confirmation is cached.
- Gateway routes are configurable and default off (`CATALOG_READS_ENABLED=false`). Gateway+Catalog `mvn verify` passed. Route predicate test covers catalog GET routes and excludes show seats/bookings and writes. Gateway route predicate tests cover catalog GETs and exclude show/seat and booking routes. Live switch-on: Gateway routed the five-city list and movie `Jawan` from Catalog; provider GET returned 200. Restarted with routing off: Gateway health was UP and `/api/theatres/cities` matched the monolith response exactly (5 cities). This is process-restart rollback evidence, not failure injection.
- Local monolith `/actuator/health` was UP; existing full tests include Redis seat-lock integration (7 tests), seat lock service (8), Razorpay payment service (27), payment/order and wallet concurrency tests. This supports regression compatibility, not full browser booking/payment E2E or live Razorpay verification. No booking/seat/payment routes are routed to Catalog.
- Catalog and Gateway Actuator health are enabled; Micrometer Prometheus and OTLP tracing dependencies/configuration are present. No Collector listener was detected on 4317/4318 during this validation; trace export is not runtime verified. Prometheus is protected by authentication in Catalog.

## Automated tests and security

- Focused Gateway + Catalog verification: BUILD SUCCESS, 14 Gateway and 15 Catalog tests (0 failures/errors/skips).
- Full root Maven reactor: `mvnw -B -ntp verify` BUILD SUCCESS across all 8 reactor modules. Monolith: 344 tests, 0 failures, 0 errors, 0 skipped. Catalog: 15 tests, 0 failures/errors/skips. Gateway, contracts and all reserved modules built successfully. Surefire emitted a Testcontainers Docker autodetection message from existing optional monolith test infrastructure; the applicable suite still completed without skips.
- Trivy v0.77.0 filesystem scan with `vuln,secret,misconfig`, HIGH/CRITICAL, completed (exit 0). It found two critical advisories in four manifest instances, only in the monolith/root dependency graph: `CVE-2026-47884` and `CVE-2026-47890` affecting `org.springframework:spring-webmvc` 6.2.19; Trivy lists fixed version 7.0.9. No secret or misconfiguration findings were present in the report. Findings are not suppressed; no framework major upgrade was attempted because compatibility and regression review are separate release work.
- GitHub CI result has not yet been observed for this worktree revision. Secret scanner and Trivy reports are retained under ignored `.tools/` for reproducibility.

## Remaining Phase 3 acceptance blockers

1. Provider test coverage and safe fallback behavior are incomplete for TMDB/MovieGlu/Apify; no authorized provider credentials were available for live contract parity.
2. OpenSearch runtime/index/outbox synchronization and ranked search behavior cannot be verified without a local OpenSearch process; PostgreSQL fallback is implemented and mock-tested.
3. Full endpoint parity remains incomplete: paginated movie/theatre/search endpoints, combined search suggestions and show discovery are not provided by Catalog. Do not enable Catalog route switching for customers.
4. No Clerk-valid admin token or admin write workflow exists; Catalog deliberately denies all writes.
5. No continuous snapshot reconciliation, deletion/timestamp/provider metadata transfer, post-commit failure rollback injection, or source freshness SLA exists. Monolith stays single writer.
6. Gateway live rollback after latest route expansion, Catalog failure behavior through Gateway, and end-to-end discovery-to-booking/Razorpay browser flow remain unverified.
7. OpenTelemetry Collector trace export is not runtime verified. Critical Spring advisories remain open.

Phase 3 is **not accepted**. Keep the Catalog route switch off by default and do not proceed to Phase 4 until these gates are reviewed and resolved.


## Phase 3A — TMDB HTTP 401 discrepancy (verified)

Starting revision: `4923d8f` on `microservices-migration`. Scope was limited to this discrepancy; no live TMDB credential or provider call was used.

- Reproduced an unauthenticated real HTTP GET to `http://127.0.0.1:8083/api/tmdb/now_playing` with Catalog health `UP`, isolated PostgreSQL `cinex_catalog_phase3`, and TMDB key intentionally unset: **401**, empty body, `WWW-Authenticate: Bearer resource_metadata="http://127.0.0.1:8083/.well-known/oauth-protected-resource"`.
- Spring Security TRACE showed the public GET was authorized and entered `TmdbController`. The absent key correctly caused a 503. The servlet `ERROR` redispatch to `/error` then hit `anyRequest().denyAll()`, and the resource-server entry point replaced the original 503 with the empty 401. This was an error-dispatch authorization bug, not TMDB authentication or rejection of the public GET.
- Fix: permit only servlet `ERROR` dispatches before URL rules. A direct client request to `/error` remains denied; protected endpoint rules and method policies are unchanged.
- Added embedded-Tomcat HTTP regression coverage: the no-key TMDB GET returns 503, while direct GET `/error` returns 401.
- Verification: `mvn -B -ntp -pl catalog-service -am test` passed **16 tests, 0 failures, 0 errors, 0 skipped**, including 3 security integration tests. The freshly packaged service restarted on port 8083; health returned `UP`, TMDB returned **503** with JSON (`status:503`, `error:"Service Unavailable"`), and direct `/error` returned **401**. No provider credentials were configured or printed.
- Vulnerability scanning, other provider work, Gateway verification, and remaining Phase 3 tasks were outside this Phase 3A task and are not represented as completed here.

## Phase 3A.2 — external provider resilience (locally verified)

Starting revision: `539fccb` on `microservices-migration`. No live provider credentials, external API calls, production data, additional infrastructure, or deployment were used.

- Centralized bounded GET retry handling in `ExternalApiRetry`: default two attempts (configuration capped at three), retry only on HTTP 429/5xx and connection/read failures, with configurable backoff. Authentication/client errors and malformed responses are not retried. Google Places search and Apify actor execution use POST; neither is retried to avoid duplicate metered requests or actor runs.
- Added configurable provider base URLs for TMDB, MovieGlu, and Apify so their actual HTTP clients can be exercised against local stubs. Production host defaults are unchanged.
- Circuit breakers are shared through the existing Resilience4j registry for TMDB discovery/details, MovieGlu, Google Places, and Apify. Only transient upstream errors affect breaker statistics; bad credentials and malformed payloads do not poison availability measurements. Half-open recovery probes are covered.
- Provider fallback contracts remain non-authoritative: TMDB returns no provider movies (the existing controller reports unavailable), MovieGlu returns its established `UNCONFIGURED`/`AUTH_REJECTED`/`QUOTA_EXCEEDED`/`UNAVAILABLE` states, Google Places returns an empty discovery list, and Apify returns its established status JSON. No show schedules or bookable inventory are synthesized.
- Logs report provider name, HTTP status or exception category only. Provider bodies, request URLs, API keys, authorization headers, and tokens are not logged. Apify actor POSTs are never retried; failed requests refund the reserved listing budget when Redis is available, and lock cleanup errors do not hide the provider fallback.
- Controlled local HTTP-stub coverage: success; missing credentials/no request; invalid credentials/401; 429; 500; 503; connect/read timeout; malformed/empty payload; bounded GET attempt counts; breaker open, short-circuit, and recovery; and safe fallback/credential redaction. Apify Redis/cache collaborators are isolated mocks; the provider calls themselves use real local HTTP.
- Regression command: `mvn -B -ntp -pl api-gateway,catalog-service -am test` — **37 tests passed** across Gateway (14) and Catalog (23); zero failures, errors, or skips. Catalog tests used local PostgreSQL for the existing integration suite. `git diff --check` passed.

**External release gate:** live TMDB, MovieGlu, Google Places, and Apify credentials/authorized account behavior were not available or exercised. Controlled stubs do not establish live provider quota, account, or policy approval.
