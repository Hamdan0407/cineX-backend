# CineX Incremental Migration Plan

**Status (2026-12-14):** Phase 1 and Phase 2 are complete. Phase 3 Catalog extraction is in progress on `microservices-migration` and is not yet accepted. See `docs/PHASE3_VALIDATION.md` for measured evidence and gates. Keep Gateway routes disabled by default and the monolith as sole writer. Do not proceed to Phase 4 until Phase 3 review and approval.

## Principles and release gates

1. Keep the verified monolith deployable and retain `monolith-stable` as its recovery branch.
2. Preserve frontend API contracts through the gateway; do not require a frontend rewrite.
3. Give each service exclusive ownership of its writes. No cross-service JPA relationships or cross-database transaction.
4. Preserve business invariants before routing traffic: seat uniqueness, Redis hold ownership/TTL, booking idempotency, Razorpay signature verification, payment idempotency and refund compensation.
5. Do not send generated demo schedules or prototype payment data to users as real inventory.
6. For each extraction: establish contracts → migrate data → shadow/compare reads → run failure/concurrency tests → controlled route cutover → monitor → retain rollback → retire monolith path only after evidence.
7. No production cutover until owner approval, credentials and test environment are available, backups are restorable, and acceptance evidence is recorded.

## Phases

| Phase | Scope | Exit criteria |
|---|---|---|
| 1. Architecture audit and plan | Inspect all branches/changes and prototypes; document current state, boundaries, data ownership, ports, API/event patterns, sequence diagrams, risks, costs and rollout. Preserve monolith baseline. | Six architecture documents reviewed and approved. No service extraction. |
| 2. Monorepo foundation and gateway | **In progress.** Root Maven reactor, module conventions, compatible gateway Boot/Cloud versions, Clerk token validation, routes, trace propagation, rate limits, monolith fallback, CI and local scripts. | Full monolith regression remains green; gateway integration tests prove route/security/WebSocket behavior; rollback path verified. Evidence is tracked in `docs/PHASE2_VALIDATION.md`. |
| 3. Catalog extraction | Extract movie/theatre/show/search as one catalog boundary first; retain provider adapters and existing API response compatibility. Start with read paths; migrate provider synchronization/admin writes only after parity. | Contract/parity tests against monolith; provider timeout/quota tests; no fabricated showtimes; data reconciliation and rollback evidence; only approved catalog routes cut over. |
| 4. Customer and booking/inventory | Keep Clerk identity external; add persisted customer profile only if required. Extract authoritative inventory, Redis holds, booking, ticket metadata and booking reads as one transactional owner. | PostgreSQL uniqueness/concurrency tests prove no double booking; Redis ownership/expiry/failure tests; idempotency persists across restart/instances; E2E booking with mock payment; data reconciliation. |
| 5. Payment/wallet and notifications | Extract payment + wallet ledger (and coupons initially) with Razorpay adapter; implement booking/payment saga, outbox/inbox and idempotent notifications. | Razorpay test-mode signatures/webhooks/replay tests; duplicate and late-event tests; refund compensation; no duplicate confirmation/charge; notification retries/DLQ. |
| 6. Resilience, security and observability | Standardize timeouts, bounded retries, circuit breakers, authz, secrets, service metrics, traces, logs, alerts and runbooks. | Fault injection for every synchronous and event dependency; alerts exercised; dependency/security scan; operational ownership and rollback documented. |
| 7. End-to-end migration and deployment validation | Restore backup in isolated environment; run API, contract, booking, payment and mobile/frontend E2E regression; reconcile data; progressively switch routes with owner approval. | Measured SLOs under stated workload, complete restore/cutover/rollback rehearsal, no unresolved critical security findings, owner approves monolith retirement. |

## Recommended extraction order

1. Gateway first, with every route still targeting the stable monolith. This delivers routing/security control without changing data ownership.
2. Catalog reads, because they can be separated from booking writes when provider freshness rules are explicit. Catalog includes movies, theatres, screens, shows and search at first to avoid splitting the current relational graph.
3. Booking/inventory as one service. Redis lock acquisition is not the only guard; its database transaction and uniqueness rules remain authoritative.
4. Payment and wallet together initially, then notifications through reliable events. Payment and booking communicate through a durable workflow, not a synchronous chain that can silently lose state.
5. Extract profile or split wallet/search only when product or measured operational needs justify the added boundary.

## Migration mechanics

### API compatibility

- Capture current request/response schemas and status codes from the controller DTOs/OpenAPI before moving routes.
- Keep the existing `/api/...` paths at the gateway; route them internally to old or new owners using explicit route configuration.
- Preserve WebSocket/STOMP semantics and seat-state message shape during booking extraction.
- Version asynchronous event schemas. Use additive changes first and reject unknown required fields safely.

### Data migration

- Start with read-only source exports and destination migrations. Preserve IDs where references require them.
- Copy in bounded batches and record source/destination row counts, checksums and rejected rows.
- Use a brief write freeze or a documented change-data-capture/outbox mechanism for final catch-up; do not run uncoordinated dual writes.
- Compare read outputs and relationships before route cutover. Keep source data intact through the rollback window.
- Rollback routes to the current owner only while it remains the only writer. After new-owner writes start, rollback requires reverse reconciliation or forward-fix; document this per domain.

### Booking/payment state migration

- Preserve booking IDs, payment provider IDs, request idempotency keys, seat assignments, amounts/currency, booking states, coupon redemptions and timestamps.
- Reconcile bookings against payment records and provider test/live ledger before cutover.
- For an in-flight booking: booking owner records a pending booking/hold; payment owner creates/verifies payment; booking owner confirms only after validated captured-payment event and still-valid hold. If a capture arrives after expiry or hold loss, request idempotent refund and do not confirm seats.
- Ticket issuance and notifications follow confirmation, not payment-order creation.

## CI / test gates per extraction

- Unit and service-specific integration tests against real PostgreSQL, Redis and RabbitMQ-compatible test environments; no H2-only substitute for concurrency/integration claims.
- Consumer/provider contract tests for REST and event schemas.
- PostgreSQL unique-constraint and concurrent seat acquisition tests.
- Redis lock owner, TTL, release, fail-closed and recovery tests.
- Payment webhook raw-body signature, replay, idempotency and late-payment tests.
- End-to-end browser tests for discovery → theatre/show selection → seats → booking → Razorpay test checkout → ticket.
- Build all modules and run existing monolith regression at every migration PR.

## Rollback policy

Rollback is route-level while a service is read-only. For write-owning cutovers, the domain runbook must declare the single-writer owner, freeze point, data reconciliation, idempotency/event replay behavior, and rollback deadline before release. Do not simply point gateway traffic back at a stale monolith database after new-service writes.
