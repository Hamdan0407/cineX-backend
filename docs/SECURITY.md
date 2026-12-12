# Application security and configuration

Phase 2 uses separate branches based on Phase 1. No production deployment, paid resources, Docker or Grafana installation is included.

## Access and data boundaries

HTTP requests use verified Clerk bearer JWTs. Admin APIs require ROLE_ADMIN; ownership services verify booking, wallet, payment history and ticket access. Anonymous service calls no longer gain implicit local administrator privileges. STOMP CONNECT requires verified identity; subscriptions are limited to one numerical show seat topic and SEND is restricted to the seat-selection destination. WebSocket and CORS origins use the same explicit origin allowlist. Runtime test-auth switches have been removed.

Bearer authentication is stateless and does not accept session cookies as API credentials, so API CSRF is disabled; CORS and JWT authorized-party validation constrain browser origins. If cookie authentication is introduced, CSRF protection must be re-evaluated. Production Actuator and API docs require admin access; H2 console is disabled. Do not launch production with development/test profiles.

JPA repository parameter binding avoids constructing SQL from client input. DTO validation and service-side authorization constrain writes; no client-supplied wallet balance or checkout amount is authoritative. External provider URLs are operator configuration. Restrict outbound network access and protect runtime configuration from untrusted writes; a URL allowlist alone does not replace network controls.

## Secrets

Use `.env.security.example` for names/placeholders only. Set environment-specific Clerk issuer/JWKS and exact origins, PostgreSQL and Redis credentials, Razorpay test keys and independent webhook secret through secure runtime configuration. Never place backend secrets in VITE variables. Rotate any credentials previously shared outside their intended secret manager; no live credential was printed during this phase.

The local pattern scan found no matching private-key/credential patterns in tracked backend files or the inspected 100-commit history. This limited pattern scan is not a comprehensive entropy-based secret audit and cannot certify history is free of secrets. Owner rotation is required if any real credential was previously disclosed.

## Frontend

The isolated frontend branch protects authenticated requests from sending credentials to arbitrary origins, invalidates retries after session changes, locally generates ticket QR codes and restricts trailer embedding URLs. CSP/security headers preserve the known Clerk/Razorpay hosts. Real deployment CSP compatibility and owner-authenticated checkout remain external verification gates.

See AUTHENTICATION.md, PAYMENT_SECURITY.md, OBSERVABILITY.md and SECURITY_AUDIT_REPORT.md for evidence and limitations. Local regression tests do not establish commercial production readiness.
