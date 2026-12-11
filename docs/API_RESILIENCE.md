# External API resilience inventory

## Shared outbound HTTP policy

Catalogue/discovery REST clients use the Spring Boot configured `RestClient.Builder` through `ExternalApiRestClientFactory`, which applies a configurable connect timeout (default 2s), read timeout (default 5s), common JSON headers, HTTP client observations, and trace propagation. Configure through `EXTERNAL_API_CONNECT_TIMEOUT` and `EXTERNAL_API_READ_TIMEOUT`. The deadlines bound socket waits; they do not guarantee a whole controller request completes within that duration when the code makes multiple serial upstream calls.

| Integration | Current resilience | Failure behavior and limits |
|---|---|---|
| TMDB | Shared connect/read deadlines; bounded existing retries in catalogue/detail paths; Redis-backed cache on selected catalogue endpoints | Cache misses fail with a service error or empty optional metadata. Provider data is never synthesized. Multi-language routes make serial requests, so aggregate latency may exceed one read timeout. |
| MovieGlu | Shared deadlines, Resilience4j rate limiter and circuit breaker | Explicit `UNCONFIGURED`, `AUTH_REJECTED`, `QUOTA_EXCEEDED`, or `UNAVAILABLE` state. No generated showtimes. |
| Google Places | Shared deadlines, rate limiter, new circuit breaker | Discovery degrades to an empty list while open/unavailable. Empty means no discovered places; it is not a claim that no actual theatres exist and provides no booking inventory. |
| Apify / external listing discovery | Shared deadlines, rate limiter, Redis single-flight/budget checks and short-lived discovery cache | Provider errors propagate as an unavailable request; cached discovery is not used to confirm bookable seats or payments. Redis lock/budget failure is not silently treated as success. |
| Python AI | Existing per-client connect/read timeout and circuit breaker | AI health uses an explicit `DOWN` fallback; AI is not part of booking correctness. |
| OpenSearch | Explicit connection/socket deadlines | PostgreSQL remains the search fallback/source of truth. |
| SMTP | Explicit connect/read/write timeout (5s defaults) | Email delivery is best effort/asynchronous in relevant workflows and does not confirm or reverse a booking. |
| Razorpay | SDK integration with signature verification and payment-state checks | Shared catalogue HTTP retries do not apply. No blind financial retry was added. Review SDK timeout and duplicate-order semantics separately before increasing retry behavior. |
| Clerk | JWT/JWKS-backed authentication | No unauthenticated fallback is introduced by this phase. Authenticated calls preserve existing token-refresh behavior. |

## Metrics and traces

- Prometheus remains scrape-based at `/actuator/prometheus`; production exposes `health,prometheus` only.
- Spring Boot Actuator, the Micrometer OpenTelemetry bridge and OTLP exporter are configured. Trace export is opt-in with `OTEL_TRACING_ENABLED=true` and `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT` pointing to an approved collector. Sampling defaults to 10% (`TRACING_SAMPLE_PROBABILITY` can override it).
- Outbound `RestClient` observations create HTTP client duration/outcome metrics and can create child spans with propagated trace context. Existing server request observations and custom application trace-ID logging remain.
- Export is disabled by default so a missing collector cannot block application startup. No collector was attached in this local verification; end-to-end span receipt remains an operational check.

## Caching boundaries

- PostgreSQL is authoritative for CineX-managed movies, theatres, shows, bookings and payment state.
- Redis holds distributed seat locks and selected cache entries. Redis loss blocks protected seat-lock flows in production; it does not authorize an in-memory seat-lock fallback.
- TMDB catalogue/details and place discovery are informational. Their cache behavior must respect each upstream provider's current terms and retention rules; the application does not use cache entries to assert current seat availability.
- External theatre discovery and CineX-managed inventory are distinct. An external result is not a CineX show or bookable seat.
- Never use stale seat inventory, payment state, or a provider listing to confirm a booking.

## Retry policy

- Existing TMDB retries are bounded (at most two attempts per upstream page/request) with short delays. New retries were not added to financial endpoints.
- Rate limits and circuit breakers reject or degrade non-critical discovery instead of cascading calls. Provider-specific response headers and quota policies remain authoritative.
- 429 responses must be surfaced as throttling, not retried aggressively. Frontend error messages now explain rate-limit, network and timeout recovery without suppressing errors.
- Upstream deadlines are configurable; choose values against measured provider latency and request budget. Multiplying serial upstream calls can still produce long overall requests and should be addressed with caching/background refresh or parallelism only when data policy and ordering permit.

## Required failure validation

The automated regression suite includes a delayed local HTTP server timeout test, a Google Places local stub test that returns 429/500 until the breaker opens and then 200 to verify recovery, health-indicator failure/recovery tests, and the existing Redis/cache, API error, and booking integrity tests. No live provider quota was used. Live-provider contract behavior remains owner-dependent. Payment webhook signature/replay behavior must continue to use the dedicated payment tests, not the generic upstream retry layer.
