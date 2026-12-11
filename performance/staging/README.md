# Isolated staging blueprint

This directory documents the required isolation boundary. It does not provision
infrastructure or contain credentials.

Required services:

- PostgreSQL database/schema separate from production.
- Redis instance/database separate from production seat locks and caches.
- Razorpay test-mode key ID/secret and webhook endpoint.
- Clerk staging application and test users.
- Optional MovieGlu/Google Places/Apify credentials with staging quotas, or
  provider stubs for deterministic tests.

Required deployment controls:

- `SPRING_PROFILES_ACTIVE=prod` with staging-specific secret values.
- `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `REDIS_URL`, `RAZORPAY_KEY_ID`,
  `RAZORPAY_KEY_SECRET`, `CLERK_JWKS_URL`, `CLERK_ISSUER` scoped only to staging.
- `CORS_ALLOWED_ORIGINS` restricted to the staging frontend.
- No production database, Redis URL, payment credential, or webhook secret.
- Prometheus and Grafana reachable only from the monitoring network.

Load testing is blocked until an authorized staging base URL, test movie/show,
test Clerk token, isolated seat inventory, and k6 runtime are supplied.
