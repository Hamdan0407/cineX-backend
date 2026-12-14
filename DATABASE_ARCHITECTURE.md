# Database Ownership and Migration Strategy

## Current Phase 3 state — 2026-12-14

The monolith remains the only catalog writer. Catalog Service reads an isolated local PostgreSQL database (`cinex_catalog_phase3`) populated by the documented snapshot script. This is an isolated development/test migration, not production ownership transfer. Its SELECT-only runtime role and separate migration owner are tested; the legacy monolith still owns booking, seat-lock and payment state. See `docs/CATALOG_DATA_MIGRATION.md` and `docs/PHASE3_VALIDATION.md`.

## Target ownership

Use separate PostgreSQL databases per service in production where practical. For local development, separate logical databases or isolated schemas within the already-running PostgreSQL instance are acceptable, as requested, provided each service has a distinct database principal and cannot write to another owner's objects. Each service owns its Flyway migration history and schema. No cross-service JPA relationships, repositories, joins or foreign keys.

| Owner | Data owned after extraction | References to other domains |
|---|---|---|
| Catalog | Movies, provider IDs/metadata, theatres, screens, authorized show schedules and provenance, catalog/search projections | Catalog/show IDs appear as immutable references in booking snapshots; no FK to booking tables. |
| Booking | Seat inventory, holds/booking state, booking-seat assignment, ticket/QR reference, idempotency/inbox/outbox | Customer reference, catalog show reference and payment references are values/contracts, not cross-database FKs. Snapshot the title, theatre/screen, show start, price/currency and relevant booking display facts at booking time. |
| Payment-wallet | Payment attempts/provider order and payment IDs, webhook/event replay IDs, wallet ledger, wallet transactions, coupon definitions/redemptions initially | Booking/customer references are external IDs; each monetary row has stable idempotency/reference key. |
| Notification | Notification requests, delivery attempts, provider message reference, retry schedule, outbox/inbox state | Booking/user refs only; consume confirmed booking event, avoid mutable joins. |
| Customer profile (conditional) | Persisted CineX profile/preferences only if warranted | Clerk subject is external identity key; no passwords or identity-provider credential storage. |

The current monolith owns a single schema containing relational entities across these proposed boundaries. It must remain the source of truth until each domain's data cutover completes.

## Local database/port proposal

| Resource | Local port | Suggested isolated logical DB/schema | Principal |
|---|---:|---|---|
| PostgreSQL | 5432 | `cinex_catalog`, `cinex_booking`, `cinex_payments`, `cinex_notifications` | One least-privilege user per owner. |
| Redis | 6379 | Shared server initially, namespaced key prefixes; booking service owns lock keys | Dedicated ACL/user where available; distinct key prefix and TTL policy. |
| RabbitMQ | 5672 | vhost `/cinex-dev`; management port 15672 bound to localhost only | Per-service credentials and least-privilege permissions. |

The legacy monolith may use its existing database during transition. Do not point extracted services at the monolith schema with broad privileges as a shortcut.

## Migration procedure

1. Inventory tables, constraints, indexes, volume, write rate and relationships from a consistent backup. No production data changes in Phase 1.
2. Add target service Flyway migrations that create the new owner's schema from reviewed DDL. Pin schema version and migration checksum in release artifacts.
3. Create service-specific least-privilege database users; validate denied cross-service access.
4. Export/copy data in resumable batches. Preserve stable business IDs, timestamps, monetary precision/currency, uniqueness keys and provider references. Record row counts/checksums and rejected rows.
5. Reconcile relationships as references. Validate bookings ↔ seats ↔ payments and wallet ledger balances with domain invariants.
6. Shadow reads or compare sampled/complete query results before traffic cutover. Shadow mode must not trigger writes, payments or provider side effects.
7. Establish a single-writer cutover. Use a maintenance/freeze window or a separately reviewed change-capture/outbox tailing strategy; no naive dual-write.
8. Route reads then writes only after parity and concurrency tests. Keep original tables untouched through a stated rollback period.
9. After new-owner writes begin, rollback is not a gateway-only operation: freeze writes and reconcile/replay changes or forward-fix. Each phase requires a written runbook.
10. Archive/retire source tables only after signed reconciliation, backup restore verification, retention approval and explicit release decision.

## Booking and payment integrity

- Keep booking rows and seat assignments in the booking database transaction, backed by database uniqueness/locking constraints. Redis holds are short-lived, owner-bound and fail closed when Redis cannot confirm acquisition.
- Keep payment attempt, provider IDs, webhook event IDs, idempotency records, wallet ledger entries and coupon redemption invariants in payment-wallet ownership.
- Use unique constraints for provider webhook/replay IDs, idempotency scope/key, payment provider IDs, booking-seat allocation, wallet transaction reference, and coupon redemption according to the existing domain invariants.
- Do not rely on Redis TTL, in-memory maps, message delivery exactly-once claims, or browser checkout result as final booking/payment integrity.
- Use transactional outbox/inbox and a durable saga; do not use distributed XA transactions across services.

## Backup, restore and privacy gates

- Define RPO/RTO and retention with the operator before migration; verify backup restoration to an isolated database, not just successful backup creation.
- Encrypt backups and restrict access. Never copy live payment secrets or unnecessary production personal data into local/test environments.
- Mask or synthesize user data for lower environments. Keep payment credentials test-only.
- Before each service cutover, take a recoverable snapshot and record restore evidence and checksums.
