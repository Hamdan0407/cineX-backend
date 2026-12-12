# Phase 2 observability evidence

## Architecture

Spring Boot Actuator and Micrometer publish HTTP server durations/status, Hikari connection pool, JVM and application business metrics. The shared Boot RestClient builder observes outbound catalogue requests. The Micrometer OpenTelemetry bridge generates trace contexts; OTLP export is opt-in through runtime configuration. Production Actuator endpoints require administrator authorization, except health. Configure the scraper with a securely supplied token and refresh it; do not commit tokens in Prometheus YAML.

## Business metrics

Existing counters track booking attempts, success/failure, generated tickets, booking amounts and duration. Phase 2 adds `cinex.seat.lock.requests` with only the fixed outcome values `held`, `conflict`, and `unavailable`. These labels contain no user, booking, payment or seat identifiers. Redis seat locking remains authoritative and fails closed on outage.

## Alerts

Existing rules in `performance/observability/alerts.yml` cover p95 HTTP latency, 5xx rate, Hikari waiters and heap pressure. On 2026-12-12 native promtool 3.17.0 executed `test rules performance/observability/alerts.test.yml` successfully. These are deterministic rule tests, not proof that deployment notifications are routed or delivered. Deployment must verify Alertmanager routing, scrape authorization, CPU/down/database/Redis alerts and actual notification delivery.

## Trace verification

The existing native OpenTelemetry Collector 0.167.0 was started on loopback. A synthetic OTLP HTTP POST returned 200 and its debug exporter logged one received span at 00:24:45 local time on 2026-12-12. This verifies native collector reception independently. OtlpExportIntegrationTest additionally starts an isolated local receiver and asserts that the Spring-managed tracer exports a nonempty OTLP payload; the tracker records its actual result after the suite completes. Grafana installation/runtime verification remains deferred. No production fault injection or load tests are authorized in this phase.

## Operational ownership

The existing UptimeRobot monitor is owner-configured. No UptimeRobot credential or connector is available here to inspect its active target, interval or notifications. OWNER ACTION REQUIRED: confirm the existing health-check target and notification recipients without creating a duplicate monitor.

Logs must omit credentials, bearer tokens, webhook signatures and payment payloads. The upstream error handler logs exception class only, preventing upstream URLs or response bodies from leaking through that path. Correlation IDs remain useful without logging customer identities as metric labels. Review access and retention policies for all log sinks.
