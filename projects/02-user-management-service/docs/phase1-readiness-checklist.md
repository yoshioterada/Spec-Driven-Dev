# Phase 1 Readiness Checklist – User Management Service

Use this checklist to confirm that the User Management Service satisfies the exit criteria for Phase 1 of the implementation plan.

- [x] Spring Boot project scaffolding aligned with platform BOM and governance tooling.
  - Maven module registered under the platform parent POM, inherits BOM-managed dependencies, and compiles with Java 21.
- [x] Core profile CRUD endpoints implemented behind `/api/v1/users` with idempotency and optimistic concurrency.
  - `POST` honours `Idempotency-Key`, `PUT` requires `If-Match`, and Problem+JSON responses document validation, conflict, and precondition failures.
- [x] Persistence foundation provisioned via Liquibase migrations and transactional outbox table.
  - Tables: `profile`, `profile_contact`, `profile_creation_request`, `outbox_event`; indexes added for lookup and TTL jobs.
- [x] Baseline application configuration committed (database, Redis seed config, structured logging, feature flag placeholders).
- [x] Automated tests verifying happy-path, validation, idempotency replay, and concurrency enforcement using Testcontainers PostgreSQL.
  - `AbstractIntegrationTest` encapsulates container lifecycle; MockMvc integration tests assert headers and Problem+JSON payloads.
- [x] Local developer experience documented (README, run/test instructions, optional Testcontainers reuse tip).
- [x] CI pipeline executing lint and unit stages (GitHub Actions workflow `user-management-service-ci.yml`).
