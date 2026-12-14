# CineX Microservices Deployment Guide (Proposal)

**No infrastructure was provisioned in Phase 1 or Phase 2.** This is a deployment topology proposal for existing Render hosting and local development; validate with service owners before implementation.

## Topology

```mermaid
flowchart TB
  Web[Frontend on Vercel] -->|HTTPS| GW[Public API Gateway]
  subgraph Render private network
    GW --> Cat[Catalog service]
    GW --> Book[Booking service]
    GW --> Pay[Payment-wallet service]
    GW --> Notify[Notification worker/service]
    Cat --> CatDB[(Catalog PostgreSQL)]
    Book --> BookDB[(Booking PostgreSQL)]
    Pay --> PayDB[(Payment-wallet PostgreSQL)]
    Notify --> NotifyDB[(Notification PostgreSQL)]
    Book --> KV[(Redis-compatible Key Value)]
    Book --> MQ[(RabbitMQ private service)]
    Pay --> MQ
    Notify --> MQ
    Cat --> Providers[TMDB / MovieGlu / Places / Apify]
    Pay --> RP[Razorpay]
    Services --> Obs[Prometheus scrape / OTLP collector]
  end
  Clerk[Clerk] --> Web
```

Render private services communicate over the private network and are not directly public. Keep only the gateway public; place internal application and broker endpoints on private networking. [Render private services](https://render.com/docs/private-services)

## Port map

Keep the prototype's service ports to minimize local confusion, but correct its fallback to the actual monolith port:

| Component | Port | Exposure |
|---|---:|---|
| Frontend development server | 5173 | Local only. |
| API gateway | 8090 | Public HTTPS in hosted environment; local dev otherwise. |
| Monolith fallback | 8081 | Private/internal only; temporary during migration. |
| Notification service | 8082 | Private. |
| Catalog service | 8083 | Private. |
| Booking service | 8084 | Private. |
| Payment-wallet service | 8085 | Private. |
| Conditional profile service | 8086 | Private; no initial service until approved. |
| PostgreSQL | 5432 | Private/local; never public to browsers. |
| Redis-compatible store | 6379 | Private/local. |
| RabbitMQ AMQP / management | 5672 / 15672 | Private; management not public. |
| Prometheus / OTLP receiver | 9090 / 4317 (and 4318 if HTTP enabled) | Internal/operations only. |

The current gateway fallback configuration points to `localhost:8080`. Phase 2 must change it to an environment-configured monolith address whose local default is `http://localhost:8081` and test HTTP plus WebSocket routes. In a Render deployment, use the private service hostname, not localhost.

## Service discovery

Do not add Eureka by default for the initial Render topology. Use Render private DNS/internal hostnames injected through environment variables and deployment configuration. This avoids adding a registry service and failure mode for a small fixed service set. If dynamic discovery or multi-region routing later requires Eureka, document health, availability, authentication and startup dependencies before adding it. Local development can use fixed URLs as well.

## Configuration and secrets

Keep configuration external to images/source. Store secrets in the deployment environment's secret manager and local `.env` files ignored by Git. Include only key names and dummy values in `.env.example`.

Expected variable groups (names are illustrative; standardize in Phase 2):

- `SPRING_PROFILES_ACTIVE`, `SERVER_PORT`, `LOGGING_LEVEL_*`.
- `*_DATABASE_URL`, `*_DATABASE_USERNAME`, `*_DATABASE_PASSWORD`, pool size/timeout.
- `REDIS_HOST`, `REDIS_PORT`, TLS/ACL secret, lock TTL configuration.
- `RABBITMQ_HOST`, `RABBITMQ_PORT`, vhost, per-service credentials.
- `CLERK_ISSUER`, `CLERK_JWKS_URL`, expected audience/authorized origins; never client-trust identity headers.
- TMDB/MovieGlu/Google Places/Apify credentials only in Catalog environment; apply provider policy/quota rules.
- Razorpay key ID/secret and webhook secret only in Payment-wallet; test keys outside production; live mode requires separate explicit release approval.
- `OTEL_EXPORTER_OTLP_ENDPOINT`, service name, sampling configuration, Prometheus scrape path.

Rotate keys without committing them. Avoid logging authorization headers, webhook signatures, full payment payloads, or personal booking data.

## Build and release

Phase 2 should introduce one root Maven aggregator and a CI pipeline that builds/tests all modules plus the legacy monolith. Deploy immutable commit SHA artifacts. Release order: schemas/backward-compatible consumers → private downstream services → gateway route configuration → low-risk read route → write routes only after their complete gates. Keep the monolith deployable during this sequence.

For each release, attach: commit SHA, dependency scan, test evidence, migration checksum, health/readiness check, route smoke test, metrics/traces, rollback steps and owner. Health checks must not expose environment values or secrets.

## Render cost estimate (planning only)

Illustrative monthly floor using current listed Render prices; actual selection depends on measured memory/CPU, storage, egress, workspace plan, scaling and provider charges. No resources were purchased.

| Component assumption | Approximate listed price |
|---|---:|
| 5 always-on service instances (gateway, catalog, booking, payment-wallet, notification) at 0.5 CPU / 512 MB | 5 × $7 = $35/mo |
| Managed PostgreSQL 1 GB tier for one initial shared managed cluster | $19/mo |
| Render Key Value (Redis-compatible), small paid tier | about $10/mo |
| RabbitMQ private service on 0.5 CPU / 512 MB | from about $7/mo compute, plus operational/storage needs |
| **Indicative floor** | **about $71/mo**, before storage, egress, workspace plan, backups/scaling or other usage |

Spring services may not run reliably within 512 MB under actual load. A planning scenario at 1 CPU / 2 GB for five services is $125/mo; a 2 GB private RabbitMQ compute tier at $25/mo plus the above $19 database and ~$10 Key Value is roughly **$179/mo** before workspace, storage, egress and scaling. Separate managed PostgreSQL databases per service can cost more; a provider may instead offer one cluster with distinct databases/users, which still needs careful isolation. Render currently lists 0.5 CPU / 512 MB services at $7, 1 CPU / 2 GB at $25, PostgreSQL 1 GB at $19, and PostgreSQL storage separately; verify the live price page before budgeting. [Render pricing](https://render.com/pricing)

The free Render plans have operational limitations and are not an appropriate assumption for reliable production booking/payment services. [Render free plans](https://render.com/docs/free)

Costs above exclude Vercel, Clerk, Razorpay, external provider quotas, email delivery, logs/metrics storage, taxes and paid support. RabbitMQ is not assumed to be a managed Render product in this estimate; it requires a private service or a separately selected provider. Do not provision without explicit approval.

## Runbook gates before production cutover

- Confirm secrets exist and mode is correct; verify payment test mode in staging and prevent test mode from leaking to production.
- Verify DB restore from a recent backup and service account boundaries.
- Verify Redis outage fails seat locks closed; recover and reconcile expired holds.
- Verify RabbitMQ restart/outage and outbox replay without duplicate booking/payment effects.
- Verify provider outage behavior returns explicit unavailable/partial states without fake shows or stale bookable inventory.
- Verify Clerk authorization on gateway and every sensitive service operation.
- Verify HTTPS, CORS, rate limits, health checks, structured logs, Prometheus metrics, OTLP traces, alert delivery and rollback.
- Run end-to-end booking with authorized test accounts and Razorpay test credentials; never use live payment during validation.
