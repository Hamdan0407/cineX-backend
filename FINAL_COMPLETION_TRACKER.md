# CineX Phase 1 completion tracker

## Phase 2 — security and observability

Phase 2 is based on the verified Phase 1 branches. Backend branch: `phase2-security-observability`. Frontend branch: `phase2-frontend-security`, pushed at `cbdc925`. No merge to main, production deployment, real payment or production data changes occurred. The original homepage edits in the original frontend main worktree remain unstaged and were excluded.

Backend implementation commit `895e118e2f78f83df85b1c36bc909f984f6cf278` was pushed successfully. Frontend implementation commit `cbdc925` was pushed successfully. Local implementation/test/build gates pass; release/security clearance remains conditional on the explicit limitations below. This evidence update follows the implementation commit.

| Acceptance area | Evidence / status |
|---|---|
| Authentication | Signature bypass removed; RSA signatures, exp/nbf, issuer, audience/azp, JWKS cache/rotation/rate limits are covered by real signed fixtures. Final suite result pending below. |
| Authorization | Explicit admin and owner identities, foreign booking/wallet/ticket rejection, authenticated STOMP destination allowlist and exact origins. Anonymous admin fallback removed. |
| Payments | Stored-order constant-time HMAC; independent provider capture/amount/INR check; test-mode-only gateway; signed raw-body webhook with replay-safe financial effects; immutable success; held-seat requirement; unique order binding migration. |
| Wallet/coupons | Pessimistic locks, exact positive money, reference idempotency, no overdraft, serialized coupon eligibility/expiry/redemption. Database concurrency tests use H2, not PostgreSQL. |
| Dependencies | OSV API scan: 184 coordinates/43 matches before; 189 coordinates/3 Spring matches after; no lookup errors. Details in docs/phase2-osv-before.json and docs/phase2-osv-after.json. Retained Spring findings are not suppressed and require release review. |
| Frontend | 116 tests passed, TypeScript/production build passed; ESLint 0 errors/94 warnings; npm audit 0 vulnerabilities. Corrected security-header test separately passed (4 tests). |
| Secret/static checks | Limited credential/private-key pattern scans of both tracked repositories and inspected history found no matches. Python 3.14.3, Node 24.13.0, npm 11.6.2. No comprehensive Java SAST or entropy scan is claimed. |
| Observability | promtool 3.17.0 alert tests passed. Existing native OTLP Collector 0.167.0 received a synthetic span (HTTP 200); isolated Spring tracer export test passed. No production alert notification delivery or Redis server exporter verification is claimed. |
| Backend regressions/build | `mvnw.cmd -q test` exited 0: 344 tests / 64 suites / 0 failures / 0 errors / 0 skipped. Payment tests: 27 passed; abandoned checkout: 10 passed; real H2 wallet/coupon concurrency: 2 passed; Spring OTLP export: 1 passed. `mvnw.cmd -q -DskipTests package` exited 0. Earlier missing provider mock was corrected without bypassing verification. |
| Release limitations | Owner Clerk/Razorpay sandbox checks, PostgreSQL V7/concurrency validation, late-payment refund policy, durable notification retries, retained Spring dependency findings, UptimeRobot/scrape/alert configuration. Grafana remains deferred. |

Documentation: [Security](docs/SECURITY.md), [Authentication](docs/AUTHENTICATION.md), [Payments](docs/PAYMENT_SECURITY.md), [Observability](docs/OBSERVABILITY.md), [Audit and owner actions](docs/SECURITY_AUDIT_REPORT.md). Local evidence does not establish commercial production readiness. Phase 3 is not started.

## Phase 1 retained evidence

Scope: backend infrastructure and external API resilience, with isolated frontend error messaging. The homepage redesign is intentionally excluded. No production deployment or production load test is performed by this phase.

## Acceptance status

| Area | Result | Evidence |
|---|---|---|
| Repository isolation | Verified | Backend work is isolated on `phase1-infrastructure-resilience`; frontend work is in `phase1-frontend-resilience`. Original frontend `main` still contains its two homepage edits and untracked `.tools/`; neither was staged or modified by Phase 1. |
| Runtime infrastructure | Implemented and regression-tested | Graceful shutdown, profile-aware PostgreSQL/Redis, health/readiness and Prometheus configuration reviewed and documented. Health failures now report `DOWN` without exposing raw connection exception messages. |
| External API deadlines | Implemented and tested | Shared RestClient deadline defaults (2s connect/5s read), explicit SMTP timeouts, existing AI/OpenSearch deadlines retained. Local delayed-server test verified read timeout enforcement. |
| Circuit breaking and degradation | Implemented and tested | Existing MovieGlu breaker retained. Google Places breaker verified with local stub 429/500 failures, open-state rejection and recovery on 200. Discovery fallback is empty and non-authoritative. |
| Frontend API failures | Implemented and tested | `getApiErrorMessage` provides distinct timeout, network and HTTP 429 recovery messages; existing auth refresh and UI handling are retained. |
| Observability and secret safety | Verified in application tests; exporter pending operations | Prometheus scrape endpoint test passes; Micrometer tracing bridge creates a trace context. Production Actuator exposes health and Prometheus only. No local OTLP collector was listening on 4317/4318, so remote span export/receipt is not claimed. |
| Backend tests and build | Passed | `mvnw.cmd -q clean test`: 56 suites, 225 tests, 0 failures/errors/skips. `mvnw.cmd -q -DskipTests package`: exit 0. H2 is used for the backend suite; local Redis responded to PING/PONG. |
| Frontend tests and build | Passed in isolated worktree | `npm test`: 11 files / 94 tests passed. `npm run build`: passed. `npm run lint`: exit 0, 0 errors and 94 warnings (existing warnings outside changed API-client files). `npm ci` reported 0 known vulnerabilities in the installed frontend dependency set. |
| Push/deployment | Pushed; no deployment | Backend branch `phase1-infrastructure-resilience` pushed at `c57d0738ddb493f1b5dd6f7174d7fbbe4167fefd`. Frontend branch `phase1-frontend-resilience` pushed at `d1e60d26420cdc7f73575dcf2d89ce13a7c23661`. Both are separate from `main`; no production deployment or load test was performed. |

## Verification evidence

| Command | Outcome |
|---|---|
| `mvnw.cmd -q clean test` | Exit 0; 56 suites, 225 tests, 0 failures, 0 errors, 0 skipped. |
| `mvnw.cmd -q -DskipTests package` | Exit 0; production package built. |
| Focused local-provider tests | Exit 0; delayed HTTP timeout, Google Places 429/500 breaker opening/recovery, and DB/Redis health failure/recovery behavior pass. |
| `npm test` | Exit 0; 11 test files, 94 tests passed. |
| `npm run build` | Exit 0; production frontend build completed. |
| `npm run lint` | Exit 0; 0 errors, 94 warnings. |
| `npm ci` | Exit 0; package manager reported 0 known vulnerabilities. |
| PostgreSQL / OTLP endpoint inspection | No local PostgreSQL listener on the default port and no OTLP listener on 4317/4318 were available for service-level validation. Backend Spring integration tests use H2. |

Backend and frontend commits were pushed successfully to their phase-specific branches (see above). The final tracker update is committed separately so that the recorded evidence includes the actual pushed commit IDs. Do not mark acceptance complete based only on implementation.

## Limitations and owner-dependent checks

- Live-provider contract behavior remains unverified; local stub tests cover Google Places 429/500 and circuit recovery without consuming external API quota.
- PostgreSQL production connectivity and restore are not verified locally; the regression suite uses H2. Production DB credentials and managed-service access are owner-controlled.
- OTLP tracing was validated through Micrometer span creation, but end-to-end export was not verifiable because no local collector was listening on ports 4317/4318.
- Production database restore, Clerk domain configuration, Razorpay live verification, and Render deployment health require production owner controls and are not performed in this phase.
- The free hosting cold-start delay is controlled by hosting plan/instance behavior, not the API code. The existing owner-configured uptime monitor can reduce idle spin-down where its policy permits, but it does not guarantee warm availability.
- Grafana runtime verification remains deferred by the prior explicit instruction.
