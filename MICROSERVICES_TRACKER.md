# CineX Microservices Migration Tracker

This tracker records repository evidence and phase status. A directory or successful compile is not evidence that a service is functionally complete.

## Current status

| Area | Observed state | Status / next gate |
|---|---|---|
| Monolith | Root Maven build is one Spring Boot application; controllers, services, entities and Flyway migrations are under `src/`. Stable baseline is commit `a57c375`. | Preserved on `monolith-stable`; keep serving until replacements pass gates. |
| Migration branch | `microservices-migration` created from baseline `a57c375`. | Phase 1 documentation branch. |
| Gateway prototype | Spring Cloud Gateway on 8090; routes prototypes; fallback defaults to 8080, while monolith default is 8081. | Prototype only; fix route target and add security/contract tests in Phase 2. |
| Catalog prototype | Hard-coded five cities and sample experiences. | Demo only; no production routing. |
| Booking prototype | Process-local `ConcurrentHashMap` idempotency and generated booking ID. | Unsafe for real bookings; replace with persistence and real lock/integrity behavior in Phase 4. |
| Payment prototype | Generates synthetic order ID. | No Razorpay/database/signature/replay behavior; never route real payment traffic here. |
| Notification prototype | Logs payload and returns accepted. | No durable send/retry; replace after event delivery design. |
| User/profile | Clerk is current identity provider; no extracted service. | Do not create auth service. Profile service is conditional/later. |
| Database | Monolith uses one PostgreSQL schema and shared JPA model; Flyway V1–V7 on stable baseline. | No service-owned database exists yet. |
| Redis | Monolith uses Redis TTL seat locks; cache paths are separate. | Keep booking locks authoritative; never cache booking confirmation. |
| Messaging | Spring AMQP dependency and limited use; RabbitMQ is not yet the general domain-event backbone. | Outbox/inbox and DLQ design required before asynchronous cutover. |
| Search | Optional OpenSearch with PostgreSQL fallback/outbox. | Keep behind Catalog boundary initially. |
| Observability | Actuator/Prometheus and Micrometer tracing dependencies exist; OTLP is configurable. | Per-service dashboards/alerts and trace verification required before cutover. |

## Phase checklist

| Phase | Status | Evidence required |
|---|---|---|
| 1 — Architecture audit and migration proposal | **Complete on this branch; awaiting owner review/approval** | Six docs in repository; diff and whitespace validation; no service extraction. |
| 2 — Multi-module foundation and gateway | Not started | Maven aggregator, supported aligned versions, gateway auth/routing tests, monolith regression. |
| 3 — Catalog | Not started | API parity, provider policy/failure tests, data reconciliation, route rollback. |
| 4 — Customer/booking/inventory | Not started | Persistent idempotency, concurrency and lock failure evidence; booking E2E. |
| 5 — Payment/wallet/notifications | Not started | Razorpay test-mode, webhook/replay/idempotency, saga compensation, outbox/DLQ tests. |
| 6 — Resilience/security/observability | Not started | Fault injection, security scan, verified metrics/traces/alerts and runbooks. |
| 7 — End-to-end/deployment validation | Not started | Restore, complete E2E, SLO, cutover and rollback evidence; explicit owner approval. |

## Phase 1 validation record

- Baseline inspected: `a57c375` (`Record Phase 2 verification and release limitations`).
- `monolith-stable` points to `a57c375` and is pushed to the existing `cineX-backend` GitHub repository.
- `microservices-migration` was created from the same baseline and is isolated from the uncommitted Phase 3 backend checkout and frontend redesign checkout.
- Existing prototype folders were inspected and are explicitly classified above as non-production scaffolding.
- Documentation-only scope; no compile/test claims are made for this phase.
- Final validation to record after docs are committed: `git diff --check`; status clean after push; commit SHA and remote branch.

## Change log

| Date | Change |
|---|---|
| 2026-12-14 | Phase 1 architecture/migration documentation added; no extraction code changed. |
