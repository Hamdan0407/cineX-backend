# Phase 2 validation record

**State:** Implementation and local verification complete; remote CI and production cutover are separate gates. The critical dependency findings below remain an open security gate.

## Implemented scope

- Root Maven aggregator introduced; existing monolith moved under `monolith/` on the migration branch only.
- Prototype paths reconciled to top-level modules. Catalog, booking, payment-wallet and notification prototype endpoints were removed because they returned hard-coded or synthetic values. Those Maven modules are non-executable placeholders and are not routed.
- Gateway runs on 8090 by default and sends all existing `/api/**`, docs and `/ws/**` traffic to the preserved monolith at 8081.
- Gateway security, identity-header stripping, explicit CORS, per-process rate limiting, connect/response timeouts, structured upstream errors, Actuator/Prometheus and OTLP configuration implemented.
- Local Windows scripts, configuration examples, CI verification/security workflow and gateway integration tests added.

## Verification results

| Check | Result | Evidence |
|---|---|---|
| Stable baseline branch | Pass | Local `monolith-stable` remains at `a57c375`; remote ref also resolves to `a57c3751e8b1a7bb8409c0eb3578ef30da0b09be`. |
| Maven reactor / monolith regression | Pass | Java 17.0.15; root `mvnw.cmd -B -ntp verify`, all 8 modules successful; monolith 344 tests and gateway 13 tests, zero failures/errors/skips. |
| Gateway tests | Pass | 13 tests cover routing, query/header forwarding, webhook/public access, JWT claims/roles, forged identity headers, CORS, rate limiting, timeout normalization, unavailable upstream, response compatibility and WebSocket STOMP-frame echo. |
| PostgreSQL/Redis native local run | Pass, isolated | Existing PostgreSQL 18.1 and Memurai on localhost; isolated `cinex_phase2_test` only. Flyway validated V1–V7 and applied V7. Monolith and gateway health endpoints both returned UP. |
| Frontend API compatibility | Pass, contract-level | Existing frontend source was not changed. `GET /api/cities` returned 200 through direct monolith and gateway with identical content type and exact identical 7,617-byte JSON body. No full browser checkout/payment workflow was performed. |
| CI YAML/build workflow | Maven passed; security gate correctly blocked | GitHub Actions run `49236557104` (commit `916d43420d404dc4732f03be205225d4cae66471`): Maven reactor/build job passed; Trivy job exited 1 on the two Spring CVEs listed below. This is an expected security gate, not a clean CI result. No deploy job. |
| Dependency/secret/misconfiguration scan | Completed; dependency findings require remediation review | Trivy v0.77.0 official Windows binary; SHA-256 verified against official release checksum. Scan found two distinct Spring Framework advisories (four manifest instances), no secrets or misconfiguration findings. Trivy assigns CRITICAL; Spring's advisories classify them MEDIUM and LOW, respectively. See applicability notes below. |
| Production | Not performed | No production deployment or production data access. |

## Captured command output

```text
JAVA_HOME=C:\Program Files\Java\jdk-17 (Java 17.0.15)
.\mvnw.cmd -B -ntp -pl api-gateway -am test
PASS: 13 tests, 0 failures, 0 errors, 0 skipped

.\mvnw.cmd -B -ntp verify
PASS: 8 reactor modules; 357 total tests (344 monolith + 13 gateway),
0 failures, 0 errors, 0 skipped; all modules SUCCESS.

Local gateway/monolith integration:
GET /api/cities direct -> HTTP 200, application/json, 7,617 bytes
GET /api/cities gateway -> HTTP 200, application/json, exact body match
8081 monolith health -> UP; 8090 gateway health -> UP

Trivy v0.77.0 fs scan (vuln, secret, misconfig; HIGH/CRITICAL):
4 reported dependency instances representing 2 distinct CVEs; no secrets or
misconfigurations. Trivy rates both CRITICAL; Spring vendor ratings are MEDIUM
and LOW. No clean-scan claim. Report/cache are local ignored files under .tools/.

GitHub Actions run 49236557104:
Maven reactor and regression tests: success.
Trivy source/Maven scan: exit 1 for 2 distinct CRITICAL-rated Spring CVEs;
the root and monolith manifests each report the same two dependencies.
Earlier CI attempts exposed and fixed the missing executable bit (`bash ./mvnw`)
and a Maven Central 429 caused by the scanner's empty local dependency cache.
```

## Security findings carried forward

Trivy v0.77.0 reported the following advisories in `org.springframework:spring-webmvc:6.2.19`, twice in `pom.xml` and twice in `monolith/pom.xml` (same resolved dependency, not four distinct vulnerabilities). Trivy rates both CRITICAL; Spring's own advisory pages rate CVE-2026-47884 MEDIUM and CVE-2026-47890 LOW. Spring states `7.0.9` as the open-source fix for both; `6.2.20` is enterprise-support-only. [Spring CVE-2026-47884 advisory](https://spring.io/security/cve-2026-47884/), [Spring CVE-2026-47890 advisory](https://spring.io/security/cve-2026-47890/).

- `CVE-2026-47884` — SSRF/RCE scenario requires `XsltView` and a catch-all `/**` mapping that renders without an explicit view name. Repository search found no `XsltView` or such mapping.
- `CVE-2026-47890` — stream corruption requires SSE view fragments and attacker-controlled streamed content. The monolith has one SSE endpoint, but it emits an `SseEmitter` event containing a chat response; no SSE view fragments were found.

The vulnerable framework version remains in the dependency graph, so the scan is not clean and CI deliberately fails the HIGH/CRITICAL gate. The affected feature combinations were not found in source, which lowers evidence of direct exploitability but is not a substitute for framework remediation. Upgrade the monolith on a separately tested supported framework line before production cutover. Gateway uses a separate Boot 4.1.3 / Spring Cloud 2025.1.5 line. See [security audit report](SECURITY_AUDIT_REPORT.md).

## Release boundary

Phase 2 does not extract catalog, booking, payment, wallet or notification business logic. The frontend remains unchanged. No deployment or production routing was changed. A branch commit is not a production release. The local test database emitted a Flyway compatibility warning because PostgreSQL 18 is newer than Flyway's then-tested PostgreSQL 17 range; all migrations completed successfully in the isolated database. Local Prometheus scraping with an authorized Clerk token was not verified because production Clerk credentials are intentionally unavailable. The CI security job is intentionally red while the dependency findings remain; do not treat this branch as release-cleared.
