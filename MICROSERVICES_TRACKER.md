# CineX Microservices Migration Tracker

This tracker records repository evidence and phase status. A directory or successful compile is not evidence that a service is functionally complete.

## Current status

| Area | Observed state | Status / next gate |
|---|---|---|
| Monolith | Preserved application now under `monolith/`; stable baseline is commit `a57c375`. It independently retains Boot 3.5.16. | `monolith-stable` branch remains unchanged; keep serving until replacements pass gates. |
| Migration branch | `microservices-migration` started from `a57c375`; Phase 1 docs commit `3778158`. | Current implementation branch. |
| Gateway | Reactive Gateway on 8090 routes all existing API/docs/WebSocket paths to monolith 8081. | Local routing/security tests pass; no customer routes target placeholders. |
| Catalog module | Executable Spring Boot service on 8083 with isolated PostgreSQL read model, Flyway V1, seven database discovery endpoints and copied provider read clients. | Phase 3 in progress; full contract parity and provider cutover unverified. |
| Booking module | Top-level `booking-service`, non-executable Maven placeholder; fake in-memory idempotency endpoint removed. | Monolith owns bookings and locks until Phase 4. |
| Payment-wallet module | Top-level `payment-wallet-service`, non-executable placeholder; synthetic order endpoint removed. | Real Razorpay remains monolith-owned until Phase 5. |
| Notification module | Top-level `notification-service`, non-executable placeholder; log-only endpoint removed. | Extraction waits for durable events in Phase 5. |
| User/profile | Clerk is current identity provider; no extracted service. | Do not create auth service. Profile service is conditional/later. |
| Database | Monolith remains single writer. Isolated `cinex_catalog_phase3` read model has Flyway V1 and four migrated tables. | Snapshot migration is manual; continuous reconciliation/cutover is not implemented. |
| Redis | Monolith uses Redis TTL seat locks; cache paths are separate. | Keep booking locks authoritative; never cache booking confirmation. |
| Messaging | Spring AMQP dependency and limited use; RabbitMQ is not yet the general domain-event backbone. | Outbox/inbox and DLQ design required before asynchronous cutover. |
| Search | Optional OpenSearch with PostgreSQL fallback/outbox. | Keep behind Catalog boundary initially. |
| Observability | Actuator/Prometheus and Micrometer tracing dependencies exist; OTLP is configurable. | Per-service dashboards/alerts and trace verification required before cutover. |

## Phase checklist

| Phase | Status | Evidence required |
|---|---|---|
| 1 — Architecture audit and migration proposal | **Complete and approved** | Architecture docs committed in `3778158`. |
| 2 — Multi-module foundation and gateway | **Implemented and locally verified; security gate remains** | `docs/PHASE2_VALIDATION.md`: 8-module Maven verify, 357 passing tests, live gateway-to-monolith parity check, isolated PostgreSQL/Redis run. Trivy identified two critical Spring Framework advisories. |
| 3 — Catalog | **In progress, not accepted** | 206/62/128/4,200 row migration reconciled; native service and scoped gateway route work. Full API parity, continuous sync, OpenSearch and provider policies remain gates. |
| 4 — Customer/booking/inventory | Not started | Persistent idempotency, concurrency and lock failure evidence; booking E2E. |
| 5 — Payment/wallet/notifications | Not started | Razorpay test-mode, webhook/replay/idempotency, saga compensation, outbox/DLQ tests. |
| 6 — Resilience/security/observability | Not started | Fault injection, security scan, verified metrics/traces/alerts and runbooks. |
| 7 — End-to-end/deployment validation | Not started | Restore, complete E2E, SLO, cutover and rollback evidence; explicit owner approval. |

## Phase 1 validation record

- Baseline inspected: `a57c375` (`Record Phase 2 verification and release limitations`).
- `monolith-stable` points to `a57c375` and is pushed to the existing `cineX-backend` GitHub repository.
- `microservices-migration` was created from the same baseline and is isolated from the uncommitted Phase 3 backend checkout and frontend redesign checkout.
- Existing prototype folders were inspected and classified as non-production scaffolding before Phase 2 removed unsafe demo controllers.
- Documentation-only scope; no compile/test claims were made for Phase 1.

## Phase 2 implementation record

- Root Maven reactor has modules for `common-contracts`, `monolith`, `api-gateway`, and four non-executable reserved service modules.
- Gateway uses Boot 4.1.3 / Spring Cloud 2025.1.5; monolith stays independently pinned at Boot 3.5.16 to preserve regression behavior. The monolith's known framework advisory/support issue remains an explicit release gate.
- Gateway defaults to port 8090 and forwards REST/WebSocket traffic to monolith 8081. It does not route to business placeholders.
- Removed fake prototype business endpoints; no production DB or payment provider used.
- Final local build: 8/8 modules successful; 357 tests (344 monolith, 13 gateway), no failures/errors/skips. GitHub Actions Maven job also passed on run `49236557104`.
- Local integration: Postgres 18.1 + Memurai, isolated `cinex_phase2_test`; Flyway V1–V7 validated/applied; gateway and monolith health UP; `/api/cities` body identical through gateway vs direct backend.
- Trivy v0.77.0 found `CVE-2026-47884` and `CVE-2026-47890` in Spring Web MVC 6.2.19 (four manifest instances, two distinct findings). GitHub Actions security job correctly exits 1; no clean security status. See Phase 2 validation for vendor severity and applicability analysis.
- No frontend files changed, no production deployment, no live payment flow, and no service extraction performed. Commits are pushed on `microservices-migration`; latest SHA is recorded by Git after this documentation update.

## Change log

| Date | Change |
|---|---|
| 2026-12-14 | Phase 1 architecture proposal approved; Phase 2 Maven/gateway implementation in progress. |
| 2026-12-14 | Phase 2 gateway foundation, module reconciliation and local regression evidence completed; critical framework advisories remain open. |
| 2026-12-14 | Phase 3 isolated Catalog service, reconciled local snapshot, native PostgreSQL/Redis tests, and opt-in theatre discovery gateway switch implemented. No production cutover. |

## Phase 3A implementation record — TMDB HTTP 401 discrepancy

- On `microservices-migration` starting at `4923d8f`, reproduced unauthenticated Catalog `GET /api/tmdb/now_playing` over HTTP as 401 with an empty body while health was UP.
- TRACE proved the public request was authorized and reached the controller. Missing TMDB key produced 503; the internal servlet `ERROR` dispatch to `/error` was denied by the catch-all rule and masked the 503 as 401.
- Security now permits only `DispatcherType.ERROR` dispatches. Direct `/error` requests remain unauthorized, and protected route rules are unchanged.
- Embedded-server HTTP regression verifies TMDB no-key returns 503 and direct `/error` returns 401. Catalog Maven suite: 16 passed, no failures/errors/skips. Repackaged service health UP; live HTTP statuses after fix are TMDB 503 and `/error` 401.
- This focused fix does not accept Phase 3 or clear vulnerability, provider, Gateway, and other migration gates.

## Phase 3A.2 implementation record — external provider resilience

- Implemented bounded transient retries for idempotent TMDB and MovieGlu GET requests (two attempts by default, configurable up to three; only 429/5xx/network timeout failures). No retries for metered Google Places search POSTs or Apify actor-run POSTs.
- Reused the shared Resilience4j registry for provider circuit breakers; only transient upstream failures affect breaker state. Added local-testable base URL configuration for TMDB, MovieGlu and Apify while retaining the production defaults.
- Controlled local HTTP stubs cover provider success, missing/invalid credentials, 401/429/500/503, connection/read timeout, malformed/empty payload, bounded attempts, safe fallback, credential-safe logs, and circuit open/short-circuit/recovery. Google Places and TMDB/MovieGlu/Apify breaker recovery are exercised. Apify Redis/cache collaborators are isolated test mocks.
- Apify failed calls return its established unavailable response, refund reserved listing budget when possible, and best-effort release the distributed lock without masking the fallback. No generated showtimes/inventory were introduced.
- Verification: `mvn -B -ntp -pl api-gateway,catalog-service -am test` passed 37 tests (14 Gateway, 23 Catalog), 0 failures/errors/skips; `git diff --check` passed.
- Live provider credentials, account/quota behavior, and policy-authorized live calls remain an external release gate. This implementation does not accept Phase 3 or proceed to Phase 3B.
