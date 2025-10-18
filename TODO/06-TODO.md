# 06-Point-Service – Spec Compliance TODO

> Design reference: `design-docs/06-Point-Service.md`
> Implementation under review: `projects/06-point-service`

The following gaps were identified while comparing the current implementation with the detailed design specification. Items are ordered by urgency so they can be converted into GitHub issues for remediation.

1. **(Critical)** Missing Azure Service Bus consumers for required inbound events (Spec §2.3.1)  
   - `LoyaltyEventConsumer` only exposes helper methods and never registers a `ServiceBusProcessorClient`; no listener components exist for `Order.Order.Completed`, `Order.Order.Canceled`, `Cart.Cart.CheckedOut`, `Payment.Payment.*`, `Return.RMA.Closed`, `Campaign.Coupon.Issued`, or `FeatureFlag.Updated`.  
   - As a result, the ledger never reacts to upstream lifecycle changes, tier recalculations, or feature flag toggles.  
   → Implement resilient Service Bus processors (with DLQ routing, retry, and signature validation) per event family, map payloads to application services, and add contract tests that cover all incoming event schemas.  
   **Proposed remediation plan:** Introduce a dedicated messaging module that boots a `ServiceBusProcessorClient` per topic/subscription using managed identity, wrap handlers with signature validation and retry/backoff, persist offsets via outbox acknowledgements, route decoded payloads into new application services (order accrual, redemptions, returns, feature flags), and cover each consumer with Spring Cloud Stream contract tests plus end-to-end integration tests against the Service Bus emulator.

2. **(Critical)** Outgoing loyalty events deviate from the contract and lack the required envelope metadata (Spec §2.3.2, §4.1)  
   - `LedgerApplicationService#createAccrualEvent`/`createDeductionEvent` omit fields such as `orderId`, `reason`, and `schema_version`; `ExpirationService#createExpirationEvent` publishes `Loyalty.Points.Expired` without `expirationBatchId`; notification emissions use the non-spec name `Loyalty.Points.ExpirationWarning` instead of `Loyalty.Points.AlertIssued`.  
   - `OutboxEvent` (`domain/model/OutboxEvent.java`) has no `producer`, `schemaVersion`, or `traceId`, and the service never emits the mandated `Loyalty.Points.AuditTrail` event.  
   → Introduce an event envelope builder that stamps ULID `id`, `type`, `occurred_at`, `producer`, `schema_version`, `correlation_id`, and `trace_id`; update payload factories to include all contract fields and publish the full set of `Loyalty.*` events, backed by JSON schema tests.  
   **Proposed remediation plan:** Extend the outbox schema to carry envelope metadata, implement a centralized `LoyaltyEventFactory` that enriches payloads with contract fields and signs them, migrate existing publishers to use the factory, add the missing `Loyalty.Points.AuditTrail` flow, and enforce schema compliance via AsyncAPI based tests and consumer-driven Pact verifications in CI.

3. **(Critical)** Security controls and RBAC are disabled (Spec §12.1–§12.3)  
   - `SecurityConfig` currently disables CSRF and calls `.anyRequest().permitAll()`, so REST and admin endpoints bypass OAuth2 scope checks.  
   - No `@PreAuthorize` guards enforce `loyalty.read`, `loyalty.write`, or `loyalty.admin`, and admin APIs lack rate limiting/Conditional Access requirements.  
   → Configure the service as an OAuth2 resource server (Entra ID JWKS), add scope- and role-based annotations on controllers, protect `/admin/v1` with `hasRole('ADMIN')` plus bucket4j rate limiting, and ensure Problem+JSON is returned for unauthorized calls.  
   **Proposed remediation plan:** Enable Spring Security resource-server mode with Azure Entra JWKS, wire scope-to-role converters, annotate controllers with fine-grained `@PreAuthorize` checks, introduce a security filter that enforces rate limiting and Conditional Access headers on `/admin/v1`, add integration tests using signed JWT fixtures, and document new policies in the runbook.

4. **(Critical)** Ledger integrity and audit guardrails are missing (Spec §1.2, §7.3.1, §12.2)  
   - `LedgerApplicationService` writes single journal rows; there is no double-entry balancing, no debit/credit pairing, and no checksum chaining even though `PointsJournal` exposes a `checksum` column.  
   - Monetary values are never persisted or encrypted, and tamper detection (`Loyalty.Points.AuditTrail` / `Audit.Security.EventLogged`) is absent.  
   → Introduce a `LedgerDomainService` that computes paired debit/credit entries, stores SHA-256 checksums referencing the prior entry per customer, encrypts sensitive columns via PgCrypto, and emits audit events when invariants break.  
   **Proposed remediation plan:** Refactor ledger writes through a new domain service that enforces double-entry postings, append per-customer hash chains, enable pgcrypto column encryption with Key Vault managed keys, emit audit trail events on every mutation, and cover invariants through unit and component tests simulating corruption scenarios.

5. **(High)** REST API surface does not match the specification (Spec §6.1–§6.3)  
   - There is no `POST /api/v1/loyalty/customers/{id}/deductions`, `GET /api/v1/loyalty/customers/{id}/expirations`, or `GET /api/v1/loyalty/reservations/{reservationId}`; query endpoints do not expose filters or pagination as documented.  
   - Admin APIs (`AdminOperationsResource`) omit parameters like `fromEventId`/`dryRun`, and Problem+JSON/ETag handling is missing.  
   → Split command vs query controllers, add the missing endpoints and request models, wire optimistic locking + ProblemDetail error responses, and update the OpenAPI/AsyncAPI docs alongside integration tests.  
   **Proposed remediation plan:** Rework the controller layer into separate command/query adapters, add all missing endpoints with DTOs mirroring the spec, implement pagination and filtering, ensure responses include ETag and Problem+JSON formatting, regenerate OpenAPI definitions, and validate behaviour through Spring MVC tests and contract suites.

6. **(High)** CQRS read projections and Redis-based caches are absent (Spec §1.2, §3.1)  
   - `LoyaltyQueryResource` hits JPA repositories directly; Redis is only used for idempotency, not for the hot balance projections the spec mandates.  
   - No projection updaters or materialized views exist for storefront reads.  
   → Build projection handlers listening to ledger events, populate Redis keys such as `loyalty:balance:{customerId}` with TTLs, and refactor query endpoints to be cache-first with Postgres fallback and invalidation on mutations.  
   **Proposed remediation plan:** Implement asynchronous projection updaters that subscribe to ledger events, maintain Redis hashes for balances and reservations with structured TTL policies, switch query APIs to use cache-first reads with fallback and invalidation, and add monitoring around cache hit ratios plus integration tests with Testcontainers Redis.

7. **(High)** Feature flag lifecycle is not implemented (Spec §1.2, §2.3.1, §7.2.2)  
   - `application.yml` defines `loyalty.features.*`, but no code consults Azure App Configuration or reacts to `FeatureFlag.Updated` events; tier acceleration and fraud checks are always hardcoded.  
   → Integrate the Azure App Configuration SDK (or Spring Cloud feature flag support), cache flag snapshots, handle flag-update events, and guard tier multipliers, campaign bonuses, and fraud risk logic behind the documented `FEAT_LOYALTY_*` / `SAFE_LOYALTY_*` switches.  
   **Proposed remediation plan:** Connect to Azure App Configuration using managed identity, hydrate flag states on startup and refresh via push notifications, introduce a feature flag service abstraction consumed by business logic, wire `FeatureFlag.Updated` events to refresh caches, and add regression tests ensuring default-safe behaviour when flags are unavailable.

8. **(High)** Return adjustments, campaign bonuses, and supporting saga steps are missing (Spec §2.3.1, §7.2.1)  
   - There is no handler for `Return.RMA.Closed` to reverse or adjust points, and `Campaign.Coupon.Issued` never awards promotional points under feature flags.  
   - Cart checkout validations (`Cart.Cart.CheckedOut`) are stubbed (`logger.debug` only), so redemption reservations are not cross-checked against checkout tokens.  
   → Implement dedicated application services for return compensation and campaign bonuses, wire them to new Service Bus consumers, ensure saga consistency with Payment Cart, and extend test coverage for refund/re-issue scenarios.  
   **Proposed remediation plan:** Add return and campaign domain services that listen to the new consumers, execute compensating ledger transactions, validate redemptions against checkout tokens, propagate adjustments via saga events, and cover flows with integration tests spanning Payment Cart and Returns services.

9. **(Medium)** Observability and metric instrumentation are incomplete (Spec §11)  
   - `MetricsService` is injected but never invoked; no Micrometer timers/counters record accrual, redemption, expiration, or tier evaluation KPIs.  
   - Events/logs miss correlation metadata (`correlation_id`, `trace_id`), and `EventPublisher` does not propagate `traceparent`/`baggage`.  
   → Instrument critical flows with Micrometer timers and counters named in the spec, populate MDC/trace attributes end-to-end (HTTP → Service Bus), and align log payloads with the structured JSON contract.  
   **Proposed remediation plan:** Define Micrometer meters for each KPI, update application services to record timings and counts, enrich logging with trace and correlation IDs from incoming requests/events, propagate `traceparent` headers into outbound events, and verify observability through unit tests and manual Grafana dashboards.

10. **(Medium)** Scheduled job architecture diverges from the Quartz/Spring Batch design (Spec §2.1, §5.1, §7.2.3)  
   - `ExpirationService` relies on simple `@Scheduled` methods and lacks the `expiration_history` table or batch partitioning outlined in the ERD.  
   - No job cleans up expired reservations despite `PointsReservationRepository#findExpiringReservations`, and expiration notifications are not tracked for auditing.  
   → Introduce Quartz-backed jobs (or Spring Batch steps) for expiration and reservation cleanup, persist execution history, and implement monitoring hooks that satisfy the operational runbooks.  
   **Proposed remediation plan:** Replace ad-hoc scheduling with Quartz clustered jobs (via Spring Batch) that partition workloads, persist execution metadata and audit logs, invoke reservation cleanup plus notification dispatch, expose health metrics, and validate behaviour with job integration tests.

---

Reassess the implementation against the specification after these items are addressed, and update this backlog as the design evolves.
