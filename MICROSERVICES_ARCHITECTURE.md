# CineX Microservices Architecture Proposal

**Status:** Phase 1 architecture approved. Phase 2 foundation and gateway are in progress; no business service has been extracted.

## Executive summary

CineX is currently a Java 17 / Spring Boot 3.5.16 monolith with one deployable application, one PostgreSQL persistence boundary, shared Redis, and external integrations. The repository also contains five early microservice prototypes. Those folders are not production implementations: they contain hard-coded discovery data, in-memory booking idempotency, synthetic payment order IDs, and a log-only notification endpoint.

The recommended destination is a monorepo with a small number of independently deployable services aligned to the data and transaction boundaries already present. Start with a gateway and a read-oriented catalog extraction; keep booking/inventory and payment/wallet cohesive until their distributed transaction behavior is proven. Keep Clerk as the identity provider. Use Render private networking and environment-configured service addresses initially; defer Eureka unless deployment requirements demonstrate a need for registry-based discovery.

## Current architecture

```mermaid
flowchart LR
  Browser[React + Vite frontend] -->|HTTPS REST| App[Spring Boot monolith :8081]
  Browser <-->|STOMP / WebSocket| App
  App --> PG[(PostgreSQL: shared schema)]
  App --> Redis[(Redis: cache and authoritative TTL seat holds)]
  App --> TMDB[TMDB]
  App --> MG[MovieGlu]
  App --> Places[Google Places]
  App --> Apify[Apify / BookMyShow discovery]
  App --> Razorpay[Razorpay]
  App --> Clerk[Clerk JWT / JWKS]
  App --> Search[OpenSearch, optional; PostgreSQL fallback]
  App -. optional / limited use .-> Rabbit[RabbitMQ]
  App --> Telemetry[Prometheus metrics / optional OTLP]
```

The root `pom.xml` builds one Spring Boot application. Controllers expose movie, theatre, show, seat, booking, payment, wallet, coupon, ticket, user, search, admin and external-provider routes. `Movie`, `Theatre`, `Screen`, `Show`, `Seat`, `Booking`, `BookingSeat`, `Payment`, `User`, `Wallet`, wallet transactions and coupon entities live in one JPA application and share a schema. Flyway owns the schema migrations. Booking and payment logic share in-process services and database transactions. Seat holds use Redis Lua scripts with TTL; booking persistence also uses database locking/versioning. The `/ws` endpoint broadcasts seat changes.

External data adapters include TMDB for movie metadata, MovieGlu for showtime discovery, Google Places for theatre discovery, and Apify for BookMyShow-oriented discovery. Razorpay is the payment provider. Clerk supplies identity tokens; CineX does not need to build a replacement identity provider. OpenSearch is optional and search falls back to PostgreSQL. RabbitMQ is present as a dependency but is not currently the general-purpose domain event backbone.

## Target service boundaries

| Deployable | Owns | Key responsibilities | Recommendation |
|---|---|---|---|
| `api-gateway` | No business data | Stable frontend routes, CORS, edge rate limits, trace propagation and Clerk token verification/forwarding | Introduce first; keep monolith fallback during migration. |
| `catalog-service` | Movie, theatre, screen, show and catalog/search projection data | Movie metadata, theatre and show discovery; TMDB, MovieGlu, Google Places and Apify adapters; OpenSearch adapter and search fallback | Combine movie, theatre, show and search initially: their current data graph and provider flows are tightly connected. Do not fabricate schedules. |
| `booking-service` | Seat inventory, booking, booking-seat and ticket records | Authoritative seat availability, Redis holds, booking lifecycle, ticket/QR artifacts and booking history | Keep inventory and booking together to preserve the seat/booking consistency boundary. |
| `payment-wallet-service` | Payment records, wallet ledger/transactions, coupon/redemption records | Razorpay test/live-mode adapter, signature/webhook validation, payment idempotency, wallet ledger and compensations | Combine payment and wallet initially because funds, coupon use and payment state interact. Split only with evidence and a defined ledger contract. |
| `notification-service` | Notification outbox/delivery attempts | Email and customer notifications, retry, dead-letter handling | Extract after durable event delivery exists; ticket generation remains booking-owned. |
| `customer-profile` (later, conditional) | CineX profile/preferences only | Persisted preferences and profile extensions | Clerk remains identity owner. Add only when persisted profile needs justify a service; wishlist is currently browser-local. |

No dedicated `user-auth`, `search`, `wallet`, or `ticket` service is recommended at the start. A service is not justified by a folder name alone; every service adds deployment, security, observability, data migration and incident-response work.

### Proposed monorepo layout

```text
cineX-backend/
├── pom.xml                    # Maven reactor, Java 17, BOM/plugin management
├── monolith/                  # preserved, standalone Boot 3.5.16 application
├── api-gateway/               # Boot 4.1.3 + Cloud 2025.1.5
├── catalog-service/           # non-executable placeholder until Phase 3
├── booking-service/           # non-executable placeholder until Phase 4
├── payment-wallet-service/    # non-executable placeholder until Phase 5
├── notification-service/      # non-executable placeholder until Phase 5
├── common-contracts/          # transport records only, no JPA entities
├── docs/
├── scripts/
└── infrastructure/            # deploy manifests/config examples, no secrets
```

The former `microservices/` subtree was reconciled into top-level modules. Its hard-coded catalog, in-memory booking, synthetic payment, and log-only notification endpoints were removed; these modules are deliberately non-executable placeholders. The monolith remains available under `monolith/`. All current frontend API and WebSocket routes still target the monolith through the Gateway.

## Repository prototype audit

Current prototype folders: `api-gateway`, `catalog-service`, `booking-service`, `payment-service`, and `notification-service`.

- Gateway is configured on port 8090. Its monolith REST and WebSocket fallback defaults point to `localhost:8080`, but the monolith's documented/default application port is 8081. Correct this before using the gateway even in local integration.
- Catalog has hard-coded cities and demo experiences, including non-backed content. It is not wired to CineX persistence or provider integrations.
- Booking stores idempotency in a process-local `ConcurrentHashMap`; a restart loses keys and multiple instances do not coordinate. It is not safe for real bookings.
- Payment returns a random synthetic order ID and does not call Razorpay, persist state, validate signatures, or authenticate.
- Notification logs a payload and returns `ACCEPTED`; it does not send or persist a notification.
- The prototype services use Spring Boot 3.4.5 while the monolith uses 3.5.16. Gateway imports Spring Cloud 2024.0.1, which is aligned with Boot 3.4.x; Spring Cloud 2025.0.x is the compatible release train for Boot 3.5.x. Before Phase 2 selects versions, choose a currently supported service release and test the exact patch versions together. The compatibility table currently marks 2024.0.x end-of-life. [Spring Cloud compatibility table](https://spring.io/projects/spring-cloud/)
- The reserved service modules do not yet provide Clerk/JWT authorization, persistent service-owned storage, provider-backed catalog data, Redis holds, real payment processing, or extracted-service integration/contract tests.

## Traffic and migration shape

Use a Strangler Fig migration. Initially route the frontend through the gateway and forward all existing API paths to the monolith. Extract a bounded context only after its data contract, parity tests and rollback path are ready. Do not let both old and new services write the same business records concurrently. Read shadowing and comparison can precede a controlled write cutover.

```mermaid
flowchart LR
  UI[Frontend] --> GW[Gateway]
  GW -->|unmigrated routes| Mono[Monolith :8081]
  GW -->|catalog routes after cutover| Catalog[Catalog service]
  GW -->|booking routes after cutover| Booking[Booking service]
  GW -->|payment routes after cutover| Pay[Payment-wallet service]
  Booking -. reliable domain events .-> MQ[(RabbitMQ)]
  Pay -. payment outcome .-> MQ
  MQ -. notification events .-> Notify[Notification service]
```

## Security and operational requirements

- Preserve Clerk as the identity authority. The gateway validates token signature, issuer, audience and expiry using Clerk JWKS, but downstream services also enforce endpoint-level authorization. Do not trust client-supplied user identity headers; strip them at the edge and derive identity from a verified token or signed internal context.
- Keep Razorpay credentials and webhook secrets in the deployment platform's secret store. Use test credentials for migration verification. Verify webhook signatures against the raw request body; enforce idempotency and replay protection in persistent state.
- Seat availability and booking confirmation are authoritative data. Cache may accelerate catalog reads; it must never establish that seats are available or a payment/booking is confirmed.
- Every service needs health/readiness endpoints, structured logs, trace/correlation IDs, Micrometer metrics, OpenTelemetry propagation, bounded timeouts, and service-specific alerts before traffic moves.
- Keep service endpoints on a private network, limit database principals to owned schemas/databases, rotate secrets, and maintain backups and restore evidence.

## Known risks

| Risk | Consequence | Mitigation / gate |
|---|---|---|
| Booking/payment split creates a distributed transaction | Paid but unconfirmed booking, duplicate charge, or seat released before capture | Booking-owned saga/state machine, persisted idempotency, outbox/inbox, late-payment compensation and failure-injection tests. |
| Shared database remains during transition | Accidental cross-service table access and hidden coupling | Temporary read-only compatibility access only if documented; move ownership one domain at a time; remove cross-schema grants at cutover. |
| Provider policies/quotas and unstable API latency | Catalog/show discovery becomes slow or unavailable | Provider-specific adapters, timeouts/circuit breakers, quota-aware caching; never represent cached discovery as current bookable inventory. |
| Redis outage or lock expiry | Concurrent seat holds may race | Redis lock is a temporary hold only; database uniqueness/locking is final integrity guard; fail closed for seat acquisition and test expiry/recovery. |
| Prototype code mistaken for live implementation | Synthetic shows/bookings/payment may be shown as real | Label as demo-only and replace before routing traffic; no traffic to prototype booking/payment endpoints. |
| Spring version drift | Build/runtime incompatibility or unsupported dependencies | Align Boot and Cloud through official compatibility matrix and run all module builds/tests in CI. |
| More services increase cost and on-call burden | Free-tier sleep, memory pressure, more failure modes | Extract incrementally, measure resource needs, combine cohesive domains; maintain rollback to monolith. |

## Current migration state

Phase 1 architecture and Phase 2 foundation are complete. Phase 3 is in progress: Catalog now runs as a read-only PostgreSQL-backed service, with opt-in, read-only Gateway routes and the monolith retained as the default and sole writer. See [docs/CATALOG_SERVICE.md](docs/CATALOG_SERVICE.md) and [docs/PHASE3_VALIDATION.md](docs/PHASE3_VALIDATION.md). Provider live parity, full OpenSearch runtime, and catalog administration remain Phase 3 gates; no production cutover is authorized.
