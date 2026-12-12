# Clerk authentication

Protected requests use `Authorization: Bearer <Clerk session JWT>`. The shared
`ClerkJwtAuthenticationFilter.authenticate` method verifies HTTP and STOMP CONNECT
credentials. No issuer, profile, or test setting disables signature verification.

Configure `CLERK_ISSUER` and `CLERK_JWKS_URL` (mapped to `clerk.issuer` and
`clerk.jwks-url` in application.properties). Use the exact Clerk issuer and its
HTTPS JWKS endpoint in production. Neither endpoint nor issuer comes from token
headers or claims. Missing configuration fails authentication closed.

Restrictions can be supplied with Spring properties or environment variables:

| Property | Environment variable | Behavior |
| --- | --- | --- |
| `clerk.audience` | `CLERK_AUDIENCE` | If nonblank, `aud` must contain this exact audience. |
| `clerk.authorized-parties` | `CLERK_AUTHORIZED_PARTIES` | Comma-separated exact allowed `azp` values; defaults to `CORS_ALLOWED_ORIGINS`, falling back to `https://cinextickets.in,https://www.cinextickets.in`. |

Audience is optional. Authorized-party validation is enabled by default; its claim
is required and must exactly match an allowlisted origin. Whitespace around entries
is ignored. An explicitly empty restriction leaves that claim optional; production
should keep the authorized-party allowlist enabled. Authorized-party checks do not
replace CORS settings.

Only RS256 JWTs with a nonblank `kid`, a valid RSA signature from the configured
JWKS, exact issuer, expiration, and nonblank subject are accepted. The verifier
also checks time claims such as `nbf`. Unsigned, HMAC, expired, forged, and unknown-key
tokens are rejected, including tokens claiming `https://test.clerk.dev`.

The singleton JwkProviderBuilder provider caches at most 10 keys for one hour.
A new `kid` triggers a JWKS fetch, bounded to 10 fetches per minute with two-second
connect and read timeouts. Cached keys continue to work during JWKS outages until
their cache entries expire. Unknown keys fail closed. Rotate with a new `kid` and
overlap old/new public keys while sessions expire; removed keys may remain trusted
for up to the cache lifetime. Same-`kid` key replacement is picked up after cache
expiration. The cache and rate limit apply per application instance.

The verified subject becomes the Spring Security principal. All accepted sessions
receive `ROLE_USER`; the existing role resolver adds `ROLE_ADMIN` only from verified
admin claims. Controllers must authorize booking ownership against this principal,
never a request-supplied user ID. Authentication failures return 401; absent/invalid
configuration returns 500 on HTTP authentication attempts; authorization failures
return 403. Logs use fixed rejection messages instead of raw verification exception
text that could contain token claims.

Authentication skips only GET requests to the exact public health routes
`/actuator/health`, `/actuator/health/liveness`, `/actuator/health/readiness`, and
the public city routes `/api/cities` and `/api/cities/search`. The city routes retain
anonymous browsing even with an invalid stale token. Operations, docs, WebSocket,
and nested API routes process supplied Bearer tokens; SecurityConfig separately
decides whether a route permits anonymous requests or requires a role.

## Tests

`SignedJwtFixture` creates fresh 2048-bit RSA keys and serves public JWKS on an
ephemeral loopback HTTP port. It offers `token(subject, role)`, customizable
`token(subject)` plus `sign(builder)`, `jwksUrl()`, and key rotation helpers.
`SignedJwtTestSupport` shares a fixture across Spring contexts and registers
`clerk.issuer` / `clerk.jwks-url` using DynamicPropertySource. Tests may extend it
and use `JWT_FIXTURE`; the shared server stays alive for cached contexts. Tests
needing isolated rotation/outage behavior create and close their own fixture.
The support base also inherits ShowInventoryTestSupport for controller inventory.

`ClerkJwtAuthenticationFilterTest` exercises real signatures, issuer/time claims,
audience and authorized parties, key rotation/cache/outage/rate limits, and nested
route authentication. `JwtProtectedApiIntegrationTest` exercises signed user/admin
sessions through MockMvc. `SecurityAuthorizationTest` uses injected users for
ownership rules and a signed expired token for its authentication regression.
Injected users are test infrastructure; no production verification switch exists.

Run focused checks with:

```shell
mvn -Dtest=ClerkJwtAuthenticationFilterTest,JwtProtectedApiIntegrationTest,SecurityAuthorizationTest test
```

Run the complete backend suite with `mvn test`.
