# CineX Service Boundary and Dependency Map

## Existing domain dependency map

```mermaid
flowchart LR
  Movie[Movie] --> Show[Show]
  Theatre[Theatre] --> Screen[Screen]
  Screen --> Show
  Screen --> Seat[Seat]
  Show --> Booking[Booking]
  User[User / Clerk subject] --> Booking
  Booking --> BookingSeat[BookingSeat]
  BookingSeat --> Seat
  Booking --> Payment[Payment state]
  User --> Wallet[Wallet]
  Wallet --> WalletTx[Wallet transactions]
  Coupon[Coupon] --> Redemption[Coupon redemption]
  User --> Redemption
  Search[Search projection / outbox] -. reads .-> Movie
  Search -. reads .-> Theatre
  Search -. reads .-> Show
```

The graph demonstrates why extracting Movie, Theatre and Show as separate services on day one would force frequent cross-service composition and duplicate read models. Likewise, booking, seat inventory and ticket state are one customer-facing consistency boundary. Payment and wallet share monetary invariants and should remain cohesive initially.

## Proposed call/event graph

```mermaid
flowchart LR
  UI[React frontend] --> GW[API Gateway]
  GW --> Catalog[Catalog: movie + theatre + show + search]
  GW --> Booking[Booking + inventory + ticket refs]
  GW --> Pay[Payment + wallet + coupons]
  GW --> Profile[Optional customer profile]
  Catalog --> External[TMDB / MovieGlu / Google Places / Apify]
  Booking --> Redis[(Redis seat holds)]
  Booking --> BDB[(Booking DB)]
  Catalog --> CDB[(Catalog DB)]
  Pay --> PDB[(Payment-wallet DB)]
  Pay --> Razorpay[Razorpay]
  Booking --> MQ[(RabbitMQ via outbox)]
  Pay --> MQ
  MQ --> Notify[Notification worker]
  Notify --> NDB[(Notification DB)]
  GW -. Clerk JWT verification .-> Clerk[Clerk JWKS]
```

## Dependency direction

- Frontend depends on gateway API contracts, not service hostnames.
- Gateway depends on service routing/identity configuration, not service persistence.
- Catalog may call external data providers; other business services do not call those providers directly.
- Booking may make a narrow catalog read to validate show context, but records an immutable snapshot and does not depend on a live catalog call to confirm a seat hold.
- Payment-wallet uses Razorpay and publishes payment outcomes; it does not update booking-owned tables.
- Booking consumes payment outcomes and owns confirmation/expiration decisions; it may request a refund via a payment command/event.
- Notification consumes confirmed domain events; booking/payment critical paths do not synchronously wait for notification delivery.
- `common-contracts` may publish stable API/event schemas and identifiers. It must not become a shared entity library that couples service release cycles.

## Ownership decision log

| Candidate boundary | Decision | Reason |
|---|---|---|
| Movie / Theatre / Show | Combine as Catalog first | Current JPA graph and discovery integrations are coupled; split would add synchronous dependencies and duplicated projections without demonstrated independent scaling need. |
| Booking / inventory / ticket | Combine | Atomic seat allocation and booking state are critical; ticket generation follows confirmed booking. |
| Payment / wallet / coupons | Combine initially | All affect monetary/booking invariants and compensation. Revisit once ledger ownership and inter-service contracts are clear. |
| Search | Keep inside Catalog initially | Search indexes movie/theatre/show data; existing OpenSearch is optional with DB fallback/outbox. No independent operational need demonstrated. |
| User/auth | Clerk external; profile conditional | Avoid replacing Clerk or storing passwords. A profile service is only justified by persistent profile/product requirements. |
| Notification | Separate worker/service after outbox | Async delivery can scale/fail independently; must be durable and idempotent. |
| Eureka | Defer | Fixed Render private DNS/env URLs cover the small initial topology; registry adds an extra service/failure dependency. Revisit only if topology needs dynamic discovery. |
