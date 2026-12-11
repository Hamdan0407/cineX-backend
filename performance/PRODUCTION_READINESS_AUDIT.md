# CineX production-readiness and performance audit

Audit date: 2026-12-11 (Asia/Calcutta)

## Scope

Reviewed the React/Vite frontend, Spring Boot API, PostgreSQL/JPA access paths,
Redis configuration, HikariCP configuration, booking/payment flows, and Google
Places, MovieGlu, Apify, TMDB and OpenSearch integrations.

## Measured baseline

Read-only requests were measured against the public API from the development
workstation. No load was generated against production.

| Request | Observed time |
| --- | ---: |
| `/actuator/health` cold Render instance | 47.7 s |
| `/api/cities` | 0.64 s |
| `/api/movies` | 0.96 s |
| `/api/tmdb/now_playing` | 0.71 s |
| `/api/shows/availability?city=Chennai` | 1.17 s |
| `/api/shows/bookable-movies?city=Chennai` before query optimization | 9.19 s |
| `/api/shows/bookable-movies?city=Chennai` after warm-up, before latest cache deploy | 2.25 s |

The cold health result confirms Render free-tier spin-up is a material source of
first-request latency. The bookable endpoint was the principal application
bottleneck.

## Implemented fixes

- Removed frontend eager showtime requests for every movie; showtimes are loaded
  only when a movie detail is opened.
- Replaced the backend bookable-movie N+1 show query loop with one city-level
  fetch-join query and in-memory grouping.
- Added Redis caching for city availability and bookable-movie responses. Cache
  eviction remains tied to the existing show mutations through the `shows` cache.
- Added a short-lived browser inventory cache for faster repeat visits. It is
  display-only; booking confirmation does not trust this cache.
- Added Flyway indexes for show date/language, movie/date, screen/theatre,
  theatre/city and active movie/TMDB access paths.
- Enabled the Prometheus actuator endpoint in the production profile. It remains
  protected by the existing admin actuator rule; a Prometheus collector needs an
  authenticated scrape configuration or an internal network path.
- Added k6 read-path scenarios for 100, 1,000, 5,000 and 10,000 VUs.

## Cache and external-provider policy review

- Google Places: no application cache was found around Places responses. Keep it
  that way unless a reviewed retention policy and Google terms-compliant design
  are approved.
- MovieGlu: responses are not used to create or confirm CineX inventory. The
  circuit breaker/rate limiter fallback returns an unavailable state.
- Apify/BookMyShow: cached data is discovery-only and bounded by a monthly
  budget. It must not be used for seat availability or booking confirmation.
- CineX booking flow: seat locks and final booking state remain server-side and
  use the current CineX show/seat records. The browser inventory cache is never a
  source of truth.

## Validation

- Frontend production build passed.
- Frontend test suite passed: 11 files, 93 tests.
- Backend `mvn -DskipTests package` passed after the query/index/cache changes.
- Existing backend test suite contains booking concurrency, payment idempotency,
  Redis seat-lock, external-failure and monitoring tests, but a full run was not
  completed in this audit because the suite repeatedly starts many Spring
  contexts and the local Testcontainers path was not available for a bounded
  completion.
- k6 is not installed in the current workstation, and no authorized staging URL,
  staging credentials, isolated payment provider, or isolated seat inventory was
  provided. Therefore no concurrency/load test was executed.

## Remaining risks and required follow-up

1. Render free-tier cold starts can still exceed tens of seconds. Use an always-on
   or paid instance, or a scheduled warm-up only if permitted by the platform.
2. Run the k6 suite against an authorized staging environment and record p50,
   p95, p99, error rate, DB pool saturation, Redis latency, CPU and memory at all
   four profiles.
3. Configure Prometheus/Grafana dashboards and alerts for HTTP latency/error
   rate, Hikari active/pending connections, Redis health, cache hit ratio,
   booking conflicts, payment failures and external-provider failures.
4. Add OpenTelemetry export only after selecting the collector/trace backend and
   setting sampling and PII redaction policy. No collector endpoint was present
   in the repository, so none was invented.
5. Verify the new indexes with PostgreSQL `EXPLAIN (ANALYZE, BUFFERS)` on a
   production-like dataset before rollout.

## Phase 2 execution record

- Docker, PostgreSQL client/server, and Redis CLI were not installed on the
  workstation. PostgreSQL `EXPLAIN ANALYZE`, Redis outage injection, and a real
  isolated staging environment were therefore not executed.
- k6 installation was attempted through Windows package managers. `winget` had
  no matching package and Chocolatey required an elevated shell, so k6 could not
  be installed in this session.
- Frontend suite: 11 files and 93 tests passed.
- Backend package compilation passed with `mvn -DskipTests package`.
- Focused backend safety tests were started. The local suite exercised concurrent
  seat-lock behavior and payment replay/idempotency paths; Testcontainers-backed
  Redis tests could not obtain a Docker environment.
- No load was sent to the public frontend, public backend, Google Places,
  MovieGlu, Apify, TMDB, or payment providers.
- Cold-start root cause: the measured 47.7 seconds is consistent with Render
  free-tier instance wake-up and application/database initialization, not an API
  query alone. Cost-effective options are a paid always-on instance, a smaller
  always-on service for the API, or an approved scheduled warm-up. Paid changes
  require owner approval.

The isolated staging prerequisites are listed in `performance/staging/README.md`.

## Readiness conclusion

The measured application bottleneck was fixed and the code is build-verified,
but CineX is **not certified production-ready by this audit**. Staging load,
failure-injection, PostgreSQL query plans, and operational dashboards still need
evidence before a 9/10 or production-readiness claim is justified.

## Phase 2 native Windows execution update — 2026-12-11

The Docker-free run used the existing native services:

- PostgreSQL 18.1 service `postgresql-x64-18`, with isolated database
  `cinex_phase2_test`.
- Memurai 4.1.2 on `localhost:6379`, using Redis logical database 15 for the
  phase probe. `PING` and set/get succeeded.
- Spring Boot `phase2` profile on `localhost:8081`, with external provider and
  payment credentials intentionally blank.
- Official standalone k6 v2.4.0 Windows binary under the repository's local
  `.tools` directory.

Flyway validated and applied all four migrations on the isolated database.
The startup schema patch verified the five performance indexes. PostgreSQL
`EXPLAIN (ANALYZE, BUFFERS)` completed successfully for the city/date/catalog
join at 0.605 ms on the empty local dataset; this is a smoke result, not a
production-like benchmark because the isolated database has no show inventory.

The local API was verified after fixing a Redis serialization defect. A legacy
cache entry could deserialize as `LinkedHashMap`; Redis cache keys now use a
versioned `cinex:v2` namespace and the default typed serializer. The availability
endpoint returned 200 consistently on repeated requests after the fix.

Observed local read timings for the empty inventory endpoint were approximately
439 ms on the first request and 11–21 ms on subsequent warm requests. These
figures exclude Render cold-start behavior and are not representative of a
populated production database.

A 100-VU, 5-second k6 smoke run against `localhost:8081` completed 326
iterations, with HTTP p95 642 ms and p99 948 ms, but a 92.48% error rate during
the run. The errors were generated while the service was under a short burst and
the run did not meet the success threshold; therefore no 1,000/5,000/10,000-VU
claim is made. The test stayed local and did not call external providers.

Prometheus scrape configuration, Grafana starter dashboard, alert rules for
latency/5xx/database-pool/heap pressure, and a local OTLP collector configuration
are now included under `performance/observability`. A collector binary and
end-to-end trace export were not verified in this run, so distributed tracing
remains an open item.

The full backend test suite was not completed within the bounded local run.
Native PostgreSQL/Memurai startup and focused safety tests were exercised, while
the existing Testcontainers-specific Redis test still requires Docker and was
not silently weakened or replaced with H2. Frontend tests/builds and backend
packaging remain build-verified. CineX remains not production-ready pending a
populated staging dataset, successful progressive load tests, native failure
injection, complete backend test completion, and verified OTLP/Grafana operation.
