# Phase 2 Readiness Checklist – User Management Service

Use this list to confirm the service satisfies the Phase 2 exit criteria before progressing to consent/privacy work.

- [x] Liquibase migrations for `role_assignment`, `role_approval`, and `role_audit` tables aligned with ULID keys and optimistic locking.
- [x] Role grant/approve/revoke application services with Redis-backed idempotency cache and replay validation.
- [x] Dual approval workflow gated behind `FEAT_USER_DUAL_APPROVAL_ROLE_GRANT` feature flag with configurable expiry metadata.
- [x] REST APIs `/api/v1/users/{userId}/roles` implemented with Problem+JSON errors, Idempotency-Key enforcement, and integration tests covering replay semantics.
- [x] Transactional outbox events published for `User.RoleAssignment.*` types with topic resolution to `user.role.v1`.
- [ ] Consumer contract tests (Pact or Spring Cloud Contract) published and shared with downstream subscribers.
- [ ] Managed Azure Service Bus namespace wiring and deployment runbook validated (currently using local emulator/Testcontainers only).
- [x] OpenAPI specification and README updated with role lifecycle endpoints, headers, and operational guidance.
