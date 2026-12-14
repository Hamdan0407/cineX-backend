# Native Windows local development

This workflow uses the existing Maven wrapper, Java 17+ and native PostgreSQL/Redis or Memurai. It does not require Docker, Kubernetes, paid infrastructure or every future service running together.

## Requirements

- JDK 17 or newer; the gateway is verified against Java 17 bytecode. Use Java 17 for the closest production match.
- Maven Wrapper at repository root (`mvnw.cmd`).
- Native PostgreSQL and Redis-compatible service only when running the monolith integration profile; default test database is `cinex_phase2_test` and Redis is `localhost:6379`.
- Do not point `PHASE2_DB_URL`, `PHASE2_REDIS_URL`, or any `.env` value at production. Do not store real credentials in tracked files.

## Commands

```powershell
# Build and run all currently implemented tests
./scripts/build.ps1

# Run just Gateway + common contracts tests
./scripts/run-integration-tests.ps1

# In separate terminals: start the local monolith, then the gateway
./scripts/start-monolith.ps1
./scripts/start-gateway.ps1

# Check both local health endpoints; stop processes started by the scripts
./scripts/check-health.ps1
./scripts/stop-local.ps1
```

Equivalent Maven commands:

```powershell
./mvnw.cmd -B -ntp verify
./mvnw.cmd -B -ntp -pl api-gateway -am verify
./mvnw.cmd -pl monolith spring-boot:run -Dspring-boot.run.profiles=phase2
./mvnw.cmd -pl api-gateway -am spring-boot:run
```

The `phase2` monolith profile is for isolated local verification and uses a local PostgreSQL database, local Redis seat locking, synthetic inventory and payment test credentials. Missing PostgreSQL/Redis or missing local startup requirements must be reported clearly; do not replace PostgreSQL locking claims with H2-only results.

## Current ports

| App | Local port |
|---|---:|
| Monolith | 8081 |
| API Gateway | 8090 |
| Reserved catalog placeholder | 8083 (not runnable) |
| Reserved booking placeholder | 8084 (not runnable) |
| Reserved payment-wallet placeholder | 8085 (not runnable) |
| Reserved notification placeholder | 8082 (not runnable) |
| PostgreSQL | 5432 |
| Redis/Memurai | 6379 |

Do not start the reserved placeholders. They contain no executable application after Phase 2 reconciliation.

## Direct versus Gateway API check

Use the same route at `http://localhost:8081` and `http://localhost:8090`. Public GETs can be compared without identity credentials. Protected APIs need a valid local Clerk development token; a fake header is intentionally rejected. WebSocket STOMP authentication remains in the monolith.
