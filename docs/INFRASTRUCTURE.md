# CineX infrastructure and runtime notes

## Runtime topology

- React/Vite frontend is deployed separately from the Spring Boot API.
- Spring Boot exposes the API on the platform-provided `PORT` (local default `8081`). Production behavior is selected with the `prod` Spring profile.
- PostgreSQL is the system of record. Production uses environment-provided `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD`, Flyway migrations, and Hibernate schema validation (`ddl-auto=validate`).
- Redis is mandatory in production because distributed seat holds depend on it (`REDIS_REQUIRED=true` through `application-prod.properties`). Redis outage must fail seat-lock operations; the embedded local cache fallback is not an authoritative seat-lock fallback.
- OpenSearch is optional and has explicit connect/socket deadlines; the application falls back to PostgreSQL search.
- RabbitMQ and the AI sidecar are optional integrations. Abandoned-checkout processing is asynchronous and can be disabled with environment configuration.

## Availability and shutdown

- Health/liveness/readiness use Spring Boot Actuator. Production exposes only `health,prometheus`; health details are not public by default.
- Prometheus metrics are available to an authorized scraper at `/actuator/prometheus`. OTLP tracing uses the Micrometer OpenTelemetry bridge and is opt-in with `OTEL_TRACING_ENABLED=true` plus an approved `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT`; it defaults off when no collector is configured.
- Configure platform health checks against `/actuator/health/readiness` and keep the instance count/availability policy in the hosting platform.
- Graceful shutdown is enabled with a 20 second phase timeout so in-flight requests can complete during restarts.
- The frontend uses the existing API error surfaces for backend unavailability, network loss, timeout, and rate limiting. It does not display invented schedule or seat data.
- A third-party uptime monitor is already configured by the project owner. Do not create duplicate checks without coordinating monitor ownership.

## Resource configuration

- Hikari pool sizes and limits are environment/profile configuration, not dynamically guessed from request volume. Tune only from database connection and wait metrics.
- Redis client timeout is configurable with `REDIS_TIMEOUT`; Redis is required in production.
- Non-payment external API HTTP deadlines default to 2 seconds to connect and 5 seconds to read. Override with `EXTERNAL_API_CONNECT_TIMEOUT` and `EXTERNAL_API_READ_TIMEOUT` only when provider behavior supports it.
- SMTP connect/read/write deadlines default to 5 seconds and can be set with `MAIL_CONNECT_TIMEOUT_MS`, `MAIL_READ_TIMEOUT_MS`, and `MAIL_WRITE_TIMEOUT_MS`.
- The AI client has its own `AI_SERVICE_TIMEOUT_MS` deadline. OpenSearch has separate `OPENSEARCH_CONNECTION_TIMEOUT` and `OPENSEARCH_SOCKET_TIMEOUT` values.

## Operational checks

1. Verify `/actuator/health` and `/actuator/health/readiness` from the hosting platform.
2. Verify `/actuator/prometheus` is reachable by the authorized Prometheus scraper; do not expose additional actuator endpoints publicly.
3. Inspect `hikaricp.connections.*`, `http.server.requests`, JVM and Redis metrics during normal traffic before changing pool sizes.
4. Confirm database backups and restore procedures in the managed PostgreSQL service. No production restore was run as part of this phase.
5. Check Render health events and deploy logs alongside application metrics; a free-instance cold start is a platform behavior and cannot be eliminated by application code alone.

## Security notes

- Never put credentials in committed properties or frontend bundles. Supply provider secrets through deployment environment variables.
- Do not enable public `/actuator/env`, `/actuator/loggers`, or detailed health output in production.
- Razorpay operations are not automatically retried by the shared upstream HTTP mechanism. Financial retries require a provider-supported idempotency contract and reconciliation.
- Provider failures are not translated into successful booking, payment, or authoritative inventory responses.
