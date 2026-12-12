# Phase 2 security audit — 2026-12-12

## Findings and changes

| Finding | Severity | Remediation |
|---|---|---|
| Configured test issuer bypassed JWT signature validation | Critical when enabled outside isolated tests | Removed issuer-based bypass; signed RSA fixtures verify signatures, issuer, expiry, nbf, audience and azp; bounded JWKS caching and rotation |
| Missing service principal implicitly passed admin validation | High | Missing/anonymous/unauthenticated principals now rejected |
| WebSocket wildcard origins and unrestricted broker destinations | High | Exact shared CORS origins, authenticated CONNECT/SEND/SUBSCRIBE ACLs; verified session principal supplies seat-lock identity |
| Checkout signature not bound to stored booking order | High | Compare stored order ID before constant-time signature verification; immutable successful state and serialized replay handling |
| No server-to-server captured payment amount verification | High | Fetch provider payment and verify ID, order, captured status, INR currency and exact paise amount; test-mode-only gateway |
| Missing authenticated webhook reconciliation | High | Verify HMAC against original request body using independent secret; lock associated booking and enforce replay/seat-hold/capture checks; failure events cannot downgrade success |
| Third-party QR URLs disclosed ticket credentials | High | Generate QR codes locally in isolated frontend branch |
| Stale session refresh could replay credentials after sign-out | Medium | Session generation checks, one refresh promise, API-origin restriction |
| Wallet retry with reused reference could silently change transaction semantics | High | Validate matching amount/type and return original transaction; pessimistic row lock and negative-balance checks |
| Coupon concurrency and malformed credit inputs | High | Serialize promotion redemption, enforce eligibility/expiry and exact money validation |

## Dependency scanning

Scanner: CineX OSV API client v1 using Python standard library and the public OSV vulnerability database. Commands: `mvnw dependency:list -DincludeScope=runtime -DoutputFile=.tools/phase2-dependencies.txt` then `py performance/security_scan.py .tools/phase2-dependencies.txt .tools/phase2-osv.json`. The initial scan covered 184 resolved runtime coordinates, returned 43 advisory matches and no lookup errors. Details/severity/fixed versions are in `phase2-osv-before.json`. Findings are advisory matches, not proof of exploitability.

Compatible fixes target Jackson 2.21.7, Tomcat 10.1.59, Netty 4.1.137.Final, Guava 33.7.2-jre, OkHttp 4.12.0, JSON 20260719, Commons Lang 3.18.0, Log4j 2.25.5, RabbitMQ 5.37.1 and OpenTelemetry 1.67.0. OSV listed RabbitMQ 5.36.1 as a fix, but that artifact was absent in Maven Central; Maven returned `Could not find artifact com.rabbitmq:amqp-client:jar:5.36.1`. Central metadata confirmed 5.37.1 is published, so it was selected instead. The final post-update scan uses the newly resolved graph; tracker records the result. The scanner covers Maven jar dependencies, excluding classifier variants not recognized by its coordinate parser; it does not certify build plugins or deployed images.

Spring 6.2.19 findings GHSA-j9f9-w8pj-32f8 and GHSA-pc63-qcmh-9cmg are rated CRITICAL in OSV; GHSA-549f-4rpc-3rw9 is MODERATE. Database fixes list Spring 7.0.9. No XsltView, EscapedErrors or fragment rendering use was found in source. The assistant SSE endpoint emits a JSON object, not rendered fragments. These remain dependency findings with no currently identified vulnerable feature use; a framework upgrade or vendor-supported patch remains a release gate rather than a silently suppressed finding.

Frontend `npm audit --json` returned zero vulnerabilities for 371 dependencies. ESLint and TypeScript are the available static checks; no full Java SAST engine was installed. The limited backend secret-pattern scan found no matches in tracked files or inspected 100-commit history; absence of pattern matches is not proof that no secret was ever exposed.

## Evidence and limits

Final test counts and build exits are recorded in FINAL_COMPLETION_TRACKER.md after verification. Tests use isolated synthetic identities and local provider stubs, not owner credentials or production data. PostgreSQL-specific locking and Flyway deployment migration execution require separate environment evidence; H2 concurrency results must not be presented as PostgreSQL results. No production test payments were initiated. No production deployment or load test occurred.

Verified final result: backend 344 tests across 64 suites, 0 failures/errors/skips; backend package exit 0; frontend 116 tests passed, TypeScript/production build passed, lint 0 errors/94 warnings. Spring OTLP export and native collector transport both verified locally. Changes delivered: 51 backend files in commit `895e118`, 16 frontend files in commit `cbdc925`; the GitHub commit diffs are the complete file manifests. Both phase branches were pushed; neither was merged or deployed. Follow-up tracker/report changes contain documentation only.

## Consolidated owner actions

1. Confirm independent Clerk development/staging/production instances, issuer/JWKS, exact azp origins and optional audience; verify a real user and administrator in staging.
2. Supply Razorpay test keys and webhook secret through runtime secrets; configure test webhook delivery and exercise captured/refused/late-payment reconciliation in the sandbox.
3. Validate V7 uniqueness migration on an isolated PostgreSQL database; investigate any historical duplicate orders without deleting financial records.
4. Review remaining Spring findings and obtain a compatible vendor patch or schedule the framework migration. Do not mark the scan clean while findings remain.
5. Verify existing UptimeRobot settings, protected Prometheus scraping and alert notification delivery. Grafana runtime remains deferred.
6. Rotate any credentials previously disclosed outside approved storage; inspect organization secret-scanning alerts and provider audit logs.
