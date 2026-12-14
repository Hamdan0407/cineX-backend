# Service Communication and Event Contracts

Phase 3 adds an opt-in Catalog read service. The service/event flows below remain target contracts except for the routes documented in `docs/CATALOG_API_CONTRACTS.md`. Gateway catalog reads default off; when enabled, only GET catalog reads go to Catalog Service. All writes, show inventory, booking, seat locking and payments continue on the monolith. Rollback is a Gateway restart with `CATALOG_READS_ENABLED=false`. Catalog is a snapshot read model and can become stale; it is never authoritative for booking decisions.

## Rules

- Use synchronous HTTP/OpenFeign only when the caller needs an immediate result. Keep calls bounded by connect/read deadlines and circuit breakers. Retry only safe/idempotent operations; do not retry a payment charge or booking mutation without a persisted idempotency key.
- Use RabbitMQ for cross-service business events and work that can complete asynchronously. Producers persist the state change and outbox row in one local database transaction; a publisher forwards the outbox record. Consumers persist an inbox/event ID or equivalent deduplication key in the same transaction as their state change.
- Use dead-letter queues with alerting and replay procedures. Poison messages must not block a whole queue.
- No service calls another service's repository/database. No database foreign key crosses service ownership.
- Carry W3C trace context/correlation ID. Do not put secrets, payment credentials, raw JWTs, full card data, or unnecessary personal information in event payloads.
- A provider timeout must produce a clear unavailable state, not invented movie availability, showtime or payment status.

## Synchronous call map

| Caller → target | Use | Constraints |
|---|---|---|
| Frontend → Gateway | Existing HTTP API and WebSocket/STOMP entry point | Preserve `/api/...` contracts and current auth behavior. |
| Gateway → service | Route request to one owner | Validate Clerk JWT at edge; downstream re-check permission and trusted identity context. Strip caller-supplied identity headers. |
| Catalog → external providers | TMDB, MovieGlu, Google Places, Apify | Provider-specific timeouts, quota policy and circuit breaker; follow provider caching/display rules. |
| Booking → Catalog | Validate that the show reference is known and read its immutable show/price snapshot | No seat/inventory or booking confirmation from catalog cache. Short timeout; store necessary show snapshot in booking-owned record. |
| Payment-wallet → Razorpay | Create order, verify signature/status, request refund | Idempotency key, signed webhook validation, replay prevention, test mode for validation. |
| Booking → Payment-wallet | Request payment order when workflow requires immediate order response | Idempotent command; durable booking state precedes request. Payment result returns by signed/provider-verified event or explicit status reconciliation. |

Avoid cyclic synchronous chains. In particular, Catalog must not call Booking to render a listing, and Notification must not be on the booking confirmation critical path.

## Initial event catalog (proposed, versioned)

| Event | Producer | Consumer(s) | Essential payload fields |
|---|---|---|---|
| `BookingPaymentRequested.v1` | Booking | Payment-wallet | `eventId`, `bookingId`, `userRef`, amount in minor units, currency, idempotency key, occurred time. |
| `PaymentOrderCreated.v1` | Payment-wallet | Booking | `eventId`, `bookingId`, provider order reference, payment attempt reference, amount/currency, status. |
| `PaymentCaptured.v1` | Payment-wallet | Booking, Notification after confirmation only | `eventId`, `bookingId`, provider payment reference, amount/currency, verification timestamp. |
| `PaymentFailed.v1` | Payment-wallet | Booking | `eventId`, `bookingId`, payment attempt reference, normalized failure code (no provider secret/body). |
| `BookingConfirmed.v1` | Booking | Notification, optional analytics | `eventId`, `bookingId`, user reference, ticket reference, show reference, occurred time. Avoid seat-level PII unless needed. |
| `BookingExpired.v1` | Booking | Payment-wallet | `eventId`, `bookingId`, reason, payment state; consumer checks whether a late capture requires refund. |
| `RefundRequested.v1` | Booking/payment workflow | Payment-wallet | `eventId`, booking/payment references, refund amount/currency, stable idempotency key, reason. |
| `RefundCompleted.v1` / `RefundFailed.v1` | Payment-wallet | Booking, Notification | `eventId`, booking/payment references, refund reference, status and timestamp. |

Event schemas must live in version control (for example under `common-contracts/events/`) with compatibility tests. `common-contracts` must contain DTO/schema contracts only, never shared JPA entities or service business logic.

## Booking/payment saga

The recommended initial workflow is a Booking-owned durable process/state machine. The booking service owns seat reservation, hold lifecycle and final confirmation. Payment-wallet owns provider payment state and ledger. RabbitMQ delivers state changes through outbox/inbox, while APIs are used only for commands that need an immediate response.

```mermaid
sequenceDiagram
  actor Customer
  participant B as Booking service
  participant R as Redis seat locks
  participant DB as Booking PostgreSQL
  participant P as Payment-wallet service
  participant RP as Razorpay
  participant MQ as RabbitMQ
  participant N as Notification service
  Customer->>B: Request seat hold + booking (idempotency key)
  B->>R: Atomic acquire seat locks with owner + TTL
  R-->>B: Lock granted / conflict
  B->>DB: Create PENDING_PAYMENT booking + outbox
  B->>P: Create payment order (stable idempotency key)
  P->>RP: Create order in configured mode
  RP-->>P: Provider order reference
  P->>MQ: PaymentOrderCreated (via outbox)
  MQ-->>B: PaymentOrderCreated
  B-->>Customer: Checkout details
  Customer->>RP: Complete hosted checkout
  RP->>P: Signed webhook / browser verification
  P->>P: Verify signature, amount, order and replay/idempotency state
  P->>MQ: PaymentCaptured or PaymentFailed (via outbox)
  MQ-->>B: Payment outcome
  B->>R: Verify/retain owned hold
  B->>DB: Confirm booking or expire/reject; persist outbox
  alt captured and hold remains valid
    B->>R: Commit/release held seats as booked
    B->>MQ: BookingConfirmed
    MQ-->>N: Send notification asynchronously
  else failed, expired, or hold lost after capture
    B->>MQ: BookingExpired / RefundRequested
    MQ-->>P: Compensate with idempotent refund when captured
  end
```

The exact Redis/PostgreSQL order and recovery semantics must be verified in implementation. Redis locks are temporary coordination, not a substitute for a database uniqueness/transaction guard. The booking must never be confirmed solely because a browser claims payment success.

## Error and retry policy

- Return stable public error codes; do not leak provider payloads or stack traces.
- Use small, bounded retry counts with jitter for transient idempotent operations. Do not retry `4xx` validation/auth errors.
- Payment creation and refund commands require durable idempotency keys. Webhook event ID/provider payment ID must be unique in persistent storage.
- If RabbitMQ is unavailable, business transaction plus outbox row can commit; publisher retries later. Alert on outbox age/dead-letter growth.
- If Redis is unavailable, fail seat acquisition closed. Do not proceed with an unlocked seat.
- If payment result delivery is delayed, booking remains pending only until its defined hold deadline; reconciliation must handle late capture/refund.
