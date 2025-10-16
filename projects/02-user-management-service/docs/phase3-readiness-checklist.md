# Phase 3 Readiness Checklist – User Management Service

Use this checklist to verify that the service satisfies the exit criteria for Phase 3 (Consent, Preferences & Privacy Controls) before progressing to resilience and observability hardening.

- [x] AES-GCM encryption implemented for preference values, contact channel payloads, anonymisation backups, and outbox event signatures; keys loaded via `SecurityKeyManager` with Azure Key Vault integration and local fallbacks.
- [x] HMAC-SHA256 signing applied to outbound Service Bus events with `X-Event-Key-Id` / `X-Event-Signature` headers and verification guidance documented in the runbook.
- [x] Preference and consent APIs enforce Redis-backed rate limiting, Problem+JSON error contracts, and structured audit logging while preserving idempotency semantics.
- [x] Spring Batch anonymisation job hardened with reversible encrypted backups, backup codes, retention policy, Micrometer metrics, and virtual-thread execution.
- [x] Liquibase change sets added for `profile_anonymization_backup`, backup code column, encrypted field type updates, and outbox signature metadata.
- [x] Integration and unit tests cover encryption services, anonymisation batch behaviour, and backup retrieval edge cases (including Testcontainers verification in `ProfileAnonymizationTaskletIT`).
- [x] OpenAPI contract updated with preference headers, signed event metadata, and anonymisation status fields; README/runbook refreshed with operational procedures and cleanup script reference.
- [x] Compliance evidence packet (residual risk register excerpt, anonymisation drill log, key rotation review) uploaded to governance workspace and linked from project docs (`docs/compliance/phase3-privacy-review.md`).
- [x] Grafana / Azure Monitor dashboards for privacy metrics (`user.anonymization.batch.duration`, `user.anonymization.queue.size`, `user.preferences.rate_limit.*`) published with alert thresholds documented in `docs/runbook.md` (§ Privacy Anonymisation Batch > Observability & Dashboards).

**Next Steps Before Exit:** Attach compliance artefacts, provide dashboard URLs/screenshots, and capture anonymisation drill evidence in the shared repository.
