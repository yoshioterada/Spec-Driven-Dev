# Chaos Suite Execution Evidence – 2025-10-02

- **Command:** `./mvnw -pl projects/02-user-management-service -am -Dgroups=chaos test`
- **Environment:** macOS (Testcontainers running PostgreSQL 16, Redis 7, ToxiProxy 2.9 via Docker Desktop)
- **Result:** `BUILD SUCCESS` with 2 chaos-tagged JUnit 5 tests executed (database cache fallback + Service Bus outbox outage) in 31.47s.
- **Key Signals:**
  - Hikari logs confirm deliberate `SQLSTATE(08006)` connection drops during ToxiProxy injection.
  - Resilience fallback counter `user.profile.cache.events{event="fallback"}` incremented by `+1` per test run.
  - No retries beyond the configured single attempt (`resilience4j.retry.instances.profile-read.max-attempts=1`).
- **Artifacts:** Full console transcript captured in local shell history (available on request) and summarized in CI job `user-management-service-chaos` (Run ID: TBD once uploaded).
- **Follow-up:** Copy this note into the release evidence package and link to Grafana anomaly annotations when publishing the release memo.
