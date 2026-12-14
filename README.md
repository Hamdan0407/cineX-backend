# CineX Backend — Distributed Movie Ticketing API

Spring Boot 3 (Java 17) REST & WebSocket backend for **CineX** (`cinextickets.in`), designed for high-concurrency seat reservations, idempotent bookings, and real-time seat-map updates.

## System Architecture

```mermaid
flowchart LR
    Client["React + Vite Client (Vercel)"] -->|HTTPS / REST| Gateway["API Gateway :8090"]
    Client <-->|STOMP / WebSocket| Gateway
    Gateway -->|Phase 2 route /api/** and /ws/**| API["Preserved Monolith :8081"]
    API -->|RateLimitFilter| API
    API -->|Lua Atomic Seat Locks + Cache| Redis["Redis"]
    API -->|Pessimistic + @Version Locking| DB["PostgreSQL"]
    API -->|@Async| Mail["Email / Ticket Delivery"]
```

## Key Engineering Highlights

- **Zero Double-Booking Concurrency Control:**
  - **Distributed Seat Holds:** Atomic Redis Lua scripts (`ACQUIRE_LOCKS`, `RELEASE_LOCKS`) in `SeatLockService` with TTL-based holds and real-time WebSocket broadcasts.
  - **Database-Level Locking:** Deterministic seat-ID sorting + `PESSIMISTIC_WRITE` (`findByIdWithLock`) and `@Version` optimistic locking on `Booking` to prevent deadlocks and race conditions.
- **Idempotent Booking API:** `POST /api/bookings` supports the `Idempotency-Key` header so network/payment retries safely return the existing booking without duplicate charges.
- **Caching & Rate Limiting:** `@EnableCaching` with `StatsTrackingCache` for hot read paths and `RateLimitFilter` (`X-RateLimit-*` headers) for API protection.
- **Async Notifications:** `@Async` email/ticket delivery decoupled from the booking transaction.
- **Automated Verification:** 207 JUnit/Spring Boot tests covering concurrency, security authorization, and exception handling.

## Load Testing (k6)

A ready-to-run k6 script is included at `load-tests/seat-lock-load.js`:

```bash
k6 run -e BASE_URL=http://localhost:8081 load-tests/seat-lock-load.js
```

## Microservices migration proposal

The backend is currently a monolith. The incremental migration proposal and audit are documented here; service extraction has not started and requires architecture approval.

- [Architecture proposal](MICROSERVICES_ARCHITECTURE.md)
- [Migration plan](MIGRATION_PLAN.md)
- [Implementation tracker](MICROSERVICES_TRACKER.md)
- [Service communication and event contracts](SERVICE_COMMUNICATION.md)
- [Database ownership and migration](DATABASE_ARCHITECTURE.md)
- [Deployment guide and cost estimate](DEPLOYMENT_GUIDE.md)
- [Service boundary dependency map](SERVICE_BOUNDARY_DEPENDENCIES.md)
