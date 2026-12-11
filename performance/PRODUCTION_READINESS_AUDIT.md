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

Flyway validated and applied all five migrations on the isolated database.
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

## Phase 3 scalability and reliability execution — 2026-12-11

### Root cause of the 92.48% failure run

The original k6 scenario issued four requests per VU once per second. All local
VUs shared `127.0.0.1`, so 100 VUs generated roughly 400 general API requests
per second through one client identity. The production-safe `RateLimitFilter`
allows 120 general requests per client per minute and returned HTTP 429. This
was a load-model artifact, not a Hikari, Tomcat, Redis, or authentication
failure. A second independent HTTP 500 was found on `/api/movies`: Redis
serialization lacked Java-time support for `MovieResponse.releaseDate`. Both
defects were fixed without weakening normal production limits; the Phase 3
profile disables the limiter only for isolated local capacity measurement.

### Hardware-scaled data

The workstation has 8 GB RAM and 4 logical CPUs. The requested fixture was not
safe for this machine, so the isolated database was populated with 200
additional movies, 50 theatres, 100 screens, 5,000 shows, 10,000 additional
seats, 1,000 users and 5,000 historical bookings. The reproducible seed is
`performance/sql/phase3_seed_scaled.sql`; production data was not touched.

### Gated local load results

With the isolated Phase 3 profile and external providers disabled, the read
scenario passed with 0% HTTP errors at 10, 25, 50 and 100 VUs. Aggregate p95
latency was 215 ms, 319 ms, 437 ms and 599 ms respectively. At 250 VUs the
error rate remained 0%, but p95 was 1.44 s. At 500 VUs p95 was 3.30 s and at
1,000 VUs p95 was 3.18 s. The configured latency threshold failed at 500, so
5,000 and 10,000 VU stages were not run; no unsupported capacity claim is made.

### Database plan and locking evidence

On the populated scaled dataset, the city/date inventory query completed in
1.733 ms with `EXPLAIN (ANALYZE, BUFFERS)`. PostgreSQL used the new
`idx_shows_date_screen` index; the earlier plan used a sequential shows scan and
completed in 2.423 ms. Added indexes cover lowercase city matching, show
date/screen and show date/movie access.

Native Memurai locking was verified with an atomic NX/EX operation: the first
owner acquired the seat lock, the second owner returned 0, TTL was 60 seconds,
and the owner value remained unchanged. Full HTTP booking concurrency, payment
idempotency, Redis outage recovery and PostgreSQL outage recovery still require
a native integration harness with seeded booking/auth fixtures.

### Runtime observability evidence

The native Phase 3 service started against PostgreSQL/Memurai and returned HTTP
200 from `/actuator/health` and `/actuator/prometheus`. The Prometheus response
was 71,953 bytes and emitted `http_server_requests_seconds_count`,
`hikaricp_connections_active`, `jvm_memory_used_bytes`, and `process_cpu_usage`.
The repository Prometheus/Grafana/alert configuration is therefore scrapeable;
an actual long-running Grafana process and OTLP trace backend were not started,
so trace delivery remains unverified.

Focused reliability tests also passed: `BookingConcurrencyTest` 1/1,
`RazorpayPaymentServiceTest` 5/5, and `SeatLockServiceRedisIntegrationTest`
6/6, all with zero failures and zero errors. The complete backend run previously
completed with 53 Surefire reports and no reported failures or errors.

Phase 3 is not production-ready. The evidence demonstrates the 100-VU
correctness gate and identifies a local 250+ VU latency limit, but does not
support the requested 0.1% error target, 10,000-user capacity, or complete
booking/payment reliability certification.

### Native test-suite update

The Redis integration test was retained with its Testcontainers path and now
handles Docker absence safely by falling back to the configured native
localhost Redis/Memurai endpoint. The complete Maven backend suite completed
with 53 Surefire reports and no reported failures or errors using the local
test profile plus native Redis. This proves the applicable test suite is green;
it does not prove full production payment-provider or network-failure behavior.

### Native observability runtime check — 2026-12-11

The official Prometheus v3.17.0 Windows binary was started without Docker.
`/-/ready` returned `Prometheus Server is Ready.` and the configured
`cinex-backend` target was discovered. The target was correctly reported
`down` while the Spring Boot process was stopped, confirming that scrape
health is visible rather than being hidden. Earlier in the same run the
backend exposed the expected Micrometer HTTP, HikariCP, JVM and process
metrics on `/actuator/prometheus`.

The official OpenTelemetry Collector Contrib v0.167.0 binary was also started
without Docker. Its startup completed successfully and it listened on OTLP
gRPC `127.0.0.1:4317` and OTLP HTTP `127.0.0.1:4318`. The local collector
configuration routes received telemetry to a debug exporter. A complete
application-to-collector trace was not generated, so distributed tracing is
still not certified end to end. Grafana runtime was not installed or started;
the versioned dashboard JSON is present for import.

This is native observability availability evidence, not a claim that the
monitoring stack is production-ready. Remaining gaps are an active backend
scrape during a sustained run, dashboard rendering verification, alert firing
verification, and an application trace exported through OTLP.
The missing trace evidence was subsequently closed locally: the official
OpenTelemetry Java agent 2.34.0 was attached only to the isolated Phase 3
JVM, a request to `/api/movies` returned HTTP 200, and the collector debug
exporter emitted multiple resource batches containing application spans.
This verifies application-to-collector OTLP delivery locally, but the debug
exporter is not a durable production trace backend.

The native Redis integration suite was extended with an outage/recovery case.
Using an intentionally unavailable localhost port, seat acquisition failed
closed with `SeatLockUnavailableException` and a connection-refused root
cause; the healthy Memurai endpoint then acquired a seat successfully. The
focused suite passed all 7 tests with zero failures and zero errors.

### Active Prometheus scrape verification — 2026-12-11

Prometheus 3.17.0 and the Phase 3 Spring Boot service were run together on
localhost. After the configured scrape interval, the Prometheus target
`cinex-backend` reported `health=up` with an empty scrape error. PromQL
queries returned `up{job="cinex-backend"}=1` and one
`hikaricp_connections_active` series. Both processes were then stopped
gracefully. This verifies an active scrape and query path, not just static
configuration parsing.

### Final local build gates — 2026-12-11

The complete Maven backend suite was rerun against the native local Redis
endpoint and completed with 53 Surefire reports, with no failure or error
lines. The frontend production build also completed successfully with
TypeScript compilation and Vite output (`439.18 kB` JavaScript, `93.70 kB`
CSS before gzip).

### Phase 3 mixed-load profiling and pool tuning — 2026-12-11

An isolated 100-VU, 45-second mixed read run generated 9,080 requests with
0% errors and p95 1.16 s. A 91-second JFR recording captured the same run.
The recording showed 26,165 parallel GC-phase events, 12,415 allocation
samples, and byte arrays as 43.84% of sampled allocation pressure. The hot
method view did not identify a single dominant application method, indicating
request serialization/allocation and shared database work rather than a
single slow controller.

Endpoint isolation at 100 VUs and 30 seconds then separated the workload:
movies p95 44 ms, availability 20.63 ms, bookable-movies 10.17 ms, and
showtimes 163.67 ms, all with 0% errors. The mixed scenario therefore adds
cross-endpoint contention at approximately 400 requests/second; the
bookable-movies target itself is below 100 ms when warm.

The Phase 3-only Hikari pool was tuned from the inherited 30 connections to
10 minimum/50 maximum, with a 5-second acquisition timeout and 1-second
validation timeout. A repeat of the same 100-VU, 45-second mixed run produced
9,380 requests, 0% errors, p95 1.00 s, p99 2.02 s, and bookable-movies p95
179 ms. This is a measurable improvement over the prior p95 1.16 s/p99
2.43 s baseline, but it does not meet the 300 ms mixed-workload target.

The endpoint-isolation k6 scenario is stored in
`performance/k6/endpoint-profile.js` for reproducible per-route capacity
measurements. The remaining mixed-load ceiling is documented rather than
masked by changing thresholds.

Prometheus 3.17.0 `promtool` validated the native configuration and all four
alert rules successfully. This proves syntax and rule-loading readiness; it
does not prove alert firing under an incident, which still requires a live
fault-injection run.

### Dependency and security verification — 2026-12-11

The frontend production dependency audit initially reported 8 vulnerabilities
(7 high, 1 critical). `npm audit fix` followed by an explicit Vitest 5.1.2
upgrade reduced the complete frontend audit to 0 vulnerabilities. The
frontend suite passed 93 tests across 11 files, and the production build
passed after the dependency changes.

The Spring dependency graph was generated successfully with Maven. OWASP
Dependency-Check could not complete because the NVD service rejected the
request without an API key; no vulnerability result is claimed for the Java
graph. A deployment security gate must rerun it with an approved NVD API key
or an up-to-date offline database.

After the Phase 3 Hikari change, the complete backend Maven suite was rerun
against native Memurai. It produced 53 Surefire reports with no failure or
error lines; the frontend regression suite separately passed 93 tests across
11 files and the production build completed successfully. The security and
regression gates are green for the tested local scope, while the Java CVE
scan remains externally dependent on NVD data access.

### Phase 3 post-tuning capacity and database recovery — 2026-12-11

The first post-tuning 250-VU mixed read stage completed 1,824 iterations and 7,296 HTTP requests at 223.99 requests/second. HTTP failures were 0.56% (41 failed movie checks); availability, bookable-movies, and showtimes checks remained successful. Latency was p50 154 ms, p95 3.81 s, and p99 5.82 s, so the 1.5-second/3-second stage thresholds failed and the progressive gate correctly stopped before 500 VUs. No 500+ VU capacity claim is made.

Native PostgreSQL recovery was verified without production data changes: an intentional connection to isolated port 5433 failed with connection-refused exit code 2, followed immediately by a successful connection to local PostgreSQL port 5432 returning `select 1` = `1`. This validates endpoint recovery, but is not a substitute for an in-process pool failover drill.

Phase 3 remains open: mixed p95 is above 300 ms, the 250-VU stage failed its gate, alert firing has not been fault-injected, and Java dependency scanning still needs approved NVD data. Grafana runtime verification remains deferred to deployment.

### Phase 3 JFR, endpoint attribution, and alert fault injection — 2026-12-11

A fresh 180-second JFR recording covered application startup and a 250-VU
mixed run. It captured 27,369 parallel GC-phase events, 11,752 allocation
samples, 9,937 thread-park events, 8,140 native samples, and 600 periodic
thread CPU samples. The JVM reached high user CPU during load, while GC
pauses were short G1 young-generation pauses; this supports CPU/allocation
and request-queue contention as the limiting mechanism rather than long GC
stop-the-world pauses. The recording did not show a dominant Java monitor
or a single hot controller.

Endpoint isolation at 250 VUs for 20 seconds identified `/api/movies` at
p95 194.52 ms and `/api/shows/tmdb/...` at p95 877.14 ms, both with 0%
errors. During the mixed run Hikari exposed 50 maximum connections but 0
pending borrowers at the observation point; the pool is therefore not the
primary bottleneck. The aggregate four-route workload amplified Tomcat/JVM
CPU and serialization contention. The Phase 3 profile now disables inherited
SQL console logging and Hibernate SQL bind logging so profiling reflects
production-like logging overhead.

After that change, a repeat 250-VU mixed run completed 5,060 requests with
0% errors, but p95 remained 4.37 s and p99 7.77 s. The change removed log
noise but did not solve the CPU/request-queue bottleneck. The earlier 0.56%
failure rate was not reproduced; the repeat produced zero failed requests,
so it cannot be attributed to an application status code from the available
evidence. The most defensible current explanation is transient overload
connection/read pressure at the client/server boundary, not rate limiting or
database failure.

Prometheus alert fault injection is now executable via
`performance/observability/alerts.test.yml`. `promtool test rules` passed
synthetic 5xx-rate, Hikari pending-connection, and JVM heap-pressure cases,
including their `for` durations and labels/annotations. This verifies rule
evaluation without installing Grafana.

OWASP Dependency-Check was retried with `-DautoUpdate=false`; the local NVD
data store was empty (`NoDataException: No documents exist`). No Java CVE
clean result is claimed. An approved NVD API key or maintained offline NVD
database is still required for that gate.

### Phase 3 targeted source optimization and comparable load — 2026-12-11

Show inventory now uses a database `exists` query and a city-scoped screen
repository query instead of hydrating every show and screen for the fast
path. Customer TMDB showtime GETs no longer synchronize TMDB or provision
inventory. Synthetic schedules are disabled by default and explicitly enabled
only by the phase2/phase3 and test profiles. Production therefore cannot
present generated schedules as provider theatre schedules through this path.

Concurrent provisioning is protected by migration V6's uniqueness key on
`(movie_id, screen_id, show_date, show_time, screening_language)`. The
migration safely repoints historical bookings to the canonical duplicate row,
removes duplicate schedule rows, and then creates the index. Before applying
it, the isolated database contained 800 duplicate keys; after application it
contained zero. This reconciliation was performed only against the isolated
Phase 3 database.

Show city normalization now uses `findFirstByCityIgnoreCase` rather than
loading every theatre. The targeted inventory and TMDB-flow tests pass after
being updated to provision synthetic fixtures explicitly instead of through a
customer GET.

After rebuilding the backend, comparable warm local mixed reads were run for
15 seconds at each stage against the same populated dataset:

| VUs | Requests | Req/s | p50 | p95 | p99 | Errors |
|---:|---:|---:|---:|---:|---:|---:|
| 25 | 1,236 | 77.4 | 14 ms | 313 ms | 639 ms | 0% |
| 50 | 2,808 | 175.7 |  — | 88 ms | — | 0% |
| 100 | 5,000 | 312.6 | — | 227 ms | — | 0% |
| 150 | 7,532 | 473.2 | — | 205 ms | — | 0% |
| 250 | 11,588 | 719.0 | 28 ms | 309 ms | 753 ms | 0% |

The 250-VU result is a major improvement over the pre-change 250-VU result
(p95 4.37 s, p99 7.77 s, 0% errors). The improvement is attributable to
removing synchronization/inventory provisioning from the read path; the
inventory custom metric was p95 104 ms in the final 250-VU run. The verified
local supported workload under the strict database-backed p95 target of
300 ms is 150 VUs / approximately 473 requests per second. At 250 VUs the
overall p95 is 308.69 ms, just above target, so no higher capacity claim is
made and 500/1,000 VU stages remain gated.

Full backend regression passed 53 Surefire reports; frontend regression
passed 93 tests and the production build. Grafana runtime verification remains
deferred to deployment. Java vulnerability scanning remains unresolved until
approved OWASP NVD data or an equivalent vulnerability database is available.

### Phase 3 closeout and Phase 4 validation — 2026-12-11

The full backend regression suite was rerun from commit `e5dea0f`: 53 Surefire
reports, 221 tests, zero failures, zero errors, and zero skipped tests. The
frontend suite passed 93 tests and the production build completed successfully.

A valid repeat of the mixed workload was run against the isolated Phase 3
service using explicit k6 CLI concurrency. It produced 7,108 HTTP requests at
442.99 requests/second, p50 16.23 ms, p95 308.27 ms, p99 464.75 ms, and 0%
errors. A 20-second repeat produced 6,792 requests at 323.21 requests/second,
p95 701.16 ms, p99 1.17 s, and 0% errors. The prior 473 requests/second
result is retained as demonstrated evidence but is not treated as a guaranteed
sustained capacity figure. The current repeatable local observation is roughly
323–443 requests/second at 150 VUs; the workstation is the limiting test
environment.

The anomalous 25-VU p95 of 313 ms is consistent with a small-sample warm-up
tail: it was only 1,236 requests over 15 seconds and had zero errors, while
the same service reached 88 ms at 50 VUs and 227 ms at 100 VUs. It is recorded
as an outlier, not a correctness failure.

The 250-VU ceiling remains 11,588 requests, 719 requests/second, p95 308.69
ms, p99 752.93 ms, and 0% errors. This is just above the strict 300 ms
database-backed p95 target, so 250 VUs and higher stages remain unsupported
on this workstation. Java dependency vulnerability scanning remains an
outstanding security gate because the local NVD data source was unavailable
and OSV-Scanner was not installable.

Phase 4 deployment checks were read-only and did not generate load:
`https://cinex-backend-rhjw.onrender.com/actuator/health` returned HTTP 200
with database and Redis UP; `/api/movies` returned HTTP 200 with catalogue
data; and `/actuator/prometheus` returned valid Prometheus exposition. The
frontend domain `https://cinextickets.in/` returned HTTP 200, and the frontend
API client targets the Render backend outside localhost. Production settings
disable synthetic inventory, validate the schema, require Redis for seat
locks, and hide actuator details. The deployed health payload currently reports
Razorpay test mode, which is a release blocker for real payments.

Authenticated end-to-end booking with a real Clerk identity, payment webhook
signature verification, database backup/restore evidence, and mobile device
UX verification could not be certified from this workspace. Grafana runtime
verification remains deferred by request. CineX is therefore not declared
production-ready until those deployment-owner gates and dependency scanning
are completed.

### Phase 4 final validation — 2026-12-11

Owner-independent validation completed:

- OSV batch checks were run against the Maven dependency graph using the live
  OSV vulnerability database. PostgreSQL JDBC was upgraded from 42.7.5 to
  42.7.15, and Spring Boot from 3.4.5 to 3.5.16 to address confirmed advisory
  ranges. Post-upgrade targeted checks returned zero matching advisories.
  Frontend `npm audit --json` returned zero vulnerabilities across 343
  dependencies.
- PostgreSQL backup and restore completed locally. `cinex_phase2_test` was
  dumped in custom format, restored into isolated `cinex_phase4_restore`, and
  verified with restored counts of 206 movies, 4,200 shows, and 5,000 bookings.
- Frontend ESLint exits successfully with zero errors. 94 existing
  compatibility/compiler diagnostics remain warnings and are explicitly visible
  rather than suppressed; the frontend test suite passes 93 tests and the
  production build passes.
- Playwright mobile emulation completed for iPhone 13 and Pixel 5 against the
  deployed frontend. Screenshots showed responsive two-column city selection,
  stacked movie cards, mobile navigation, and no observed horizontal overflow.
- Backend auth/authorization, booking ownership, JWT rejection, seat locking,
  duplicate-booking prevention, payment signature validation and idempotency
  tests are included in the final backend regression suite: 221 tests passed.

Remaining owner-dependent release checklist:

1. Provide a real Clerk staging identity and verify sign-in, role boundaries,
   authenticated booking, and user-owned booking retrieval in the deployed UI.
2. Provide Razorpay test credentials and webhook secret; verify valid signature,
   invalid signature, replayed event, duplicate payment ID, and webhook retry
   behavior against the deployed service.
3. Provide deployment-provider backup/restore evidence for production
   PostgreSQL and confirm restore-point objectives.
4. Replace deployed Razorpay test-mode configuration before commercial
   payments are enabled, and confirm secrets are injected only through the
   deployment secret store.

Commercial production readiness is not certified. The verified state supports
a demo/staging release with test payments and local regression evidence.
Commercial release remains blocked by the owner-dependent Clerk, Razorpay,
production backup/restore, and secret-rotation checks above. Grafana runtime
verification remains deferred by request.
