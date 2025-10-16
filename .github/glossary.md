<!-- Converted to English-only glossary -->
# Glossary (English Only)

Purpose
This glossary maintains consistency for key terms used in `copilot-instructions.md`. For any new term added via Pull Request, include: (1) definition, (2) usage boundary, (3) relationship to existing terms.

| Category | Term | Definition | Usage Guidance | Do NOT Confuse With | Related |
|----------|------|-----------|----------------|---------------------|---------|
| Domain | Context | A bounded business domain (e.g., Inventory, Order) | Use as first element in event naming / service boundary description | Microservice (implementation unit) | Aggregate, Service |
| Domain | Aggregate | Model unit with a transactional consistency boundary (e.g., Order, StockReservation) | Middle element in `<Context>.<Aggregate>.<PastTense>` | Entity (row) | Context |
| Domain | Domain Event | Asynchronous message conveying a past business fact | Persist per source aggregate in Outbox | Command | Outbox, Envelope |
| Contract | Event Envelope | Standard wrapper containing metadata (id, type, occurred_at, …) | Mandatory for every published event | Raw payload body | Event Schema |
| Contract | Schema Version | Numeric/semantic indicator for backward compatibility control | Breaking changes forbidden; additive optional fields only | API version | Event Evolution |
| Pattern | Outbox | Persist event inside same DB transaction → async dispatch later | Required when state change must notify external parties | Plain log table | CDC, Event Relay |
| Pattern | Ledger | Immutable append-only double-entry style history (points/payment) | Projected balance view; original ledger never mutated | Bulk overwrite/replace | Reversal Event |
| Pattern | Circuit Breaker | Temporarily blocks external calls at failure rate threshold | Apply at remote/unstable dependency client layer | Retry-only strategy | Resilience |
| Pattern | Bulkhead | Resource isolation (threads/connections) preventing cascade failure | Payments / shipping / notification high-value paths | Simple thread pool split | Resilience |
| Pattern | Feature Flag | Runtime switch controlling enablement / targeting ratio | Progressive rollout + fast rollback | Compile-time constant | Progressive Rollout |
| Observability | Trace ID | Distributed transaction correlation identifier | Attach to logs / metrics / events | Span ID | Correlation |
| Observability | Metric | Time-series numeric indicator | Naming rule `domain.entity.metric` | Logs | KPI, Alert |
| Observability | Golden Signals | Latency / Traffic / Errors / Saturation core four | Base axes for SLO and dashboards | Arbitrary metrics | SLO |
| Non-Functional | SLO | Service level target (e.g., p95 < 1200ms) | Evaluate impact in PR | SLA (contract) | SLA, SLI |
| Non-Functional | Residual Risk | Remaining accepted risk post-mitigation | Record with re-evaluation date | “Known issue” list | Risk Register |
| Security | RBAC | Role-based access control | API protection / admin UI | ABAC | Authorization |
| Security | ABAC | Attribute-based access control | Future extension (warehouse/brand) | RBAC | Authorization |
| Security | PII | Personally identifiable information | Mask or hash in logs/events | Anonymized data | Data Classification |
| Security | Audit Log | Immutable record of critical actions (who/what/before-after) | Include diff hash for reconstruction | Application standard logs | Forensics |
| Security | Key Id | Identifier of signing/encryption key (rotation) | Event signature header `X-Event-Key-Id` | Static hard-coded key label | Key Rotation |
| Security | Key Rotation | Planned/emergency key renewal process | ≤180 days; emergency <4h | Immediate deletion upon regenerate | Secrets Mgmt |
| Release | Progressive Rollout | Gradually increase traffic percentage | Pair with explicit success/failure KPIs | Generic “canary” label | Feature Flag |
| Release | Rollback | Rapid prior state restore | Flag Off or blue-green revert | Destructive data reversal | Forward-only Migration |
| Data | Consistency Boundary | Synchronous transactional guarantee scope | Clarify during aggregate design | Service boundary | Aggregate |
| Data | Eventual Consistency | Temporary divergence resolved via propagation | Declare user-facing SLA & impact | “Slow sync” label | Projections |
| Data | Compensation Event | Negative/undo event representing reversal | Ledger entries / inventory reservation cancel | Direct DB overwrite | Ledger, Saga |
| Test | Contract Test | Validates provider/consumer interface compatibility | REST + Event schema gate | Unit test | Pact |
| Test | Chaos Test | Intentional failure injection validating resilience | Operate as scheduled monthly scenarios | Load test | Resilience |

## Style Guidelines

- Append new columns only at the end; deletion forbidden (backward compatibility).
- Preserve capitalization of proper nouns; avoid introducing lowercase starts unnecessarily.
- When adding a new term, enable the “Glossary Update” checkbox in the PR template.

## Abbreviations

| Abbrev | Expansion | Notes |
|--------|----------|-------|
| SLO | Service Level Objective | Non-functional target with threshold |
| SLI | Service Level Indicator | The measured value itself |
| SLA | Service Level Agreement | Contractual guarantee (different from SLO) |
| DLQ | Dead Letter Queue | Destination for events needing reprocessing |
| PII | Personally Identifiable Information | Identifiable personal data |
| RBAC | Role-Based Access Control | Role-based authorization |
| ABAC | Attribute-Based Access Control | Attribute-based authorization |
| ISR | Incremental Static Regeneration | Next.js feature |
| KPI | Key Performance Indicator | Critical business/operational metric |

## Changelog

- 2025-09-22: Initial Japanese/English version created.
- 2025-09-22: Converted to English-only version.
