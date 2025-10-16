# SkiShopEcommercePlatform Copilot Custom Instruction (English Version)

This document defines guardrails for the AI Coding Agent (Copilot) when implementing or modifying the enterprise-grade, microservices-based Ski / Snowboard Gear E‑Commerce & Store-Integrated Platform. All generated code and proposals MUST conform to these rules. When uncertainty exists, ASK CLARIFYING QUESTIONS before producing substantial code.

## 1. Purpose & Scope

Purpose: Provide a secure, scalable, resilient seasonal peak (Nov–Feb) capable ski gear commerce & service (rental / tuning) platform.

Out of Scope: Native mobile apps, physical POS hardware control, fully offline synchronization features.

Priority Order: Security > Data Integrity > Availability > Performance > Feature Velocity.

### Key Terms (Clarification)

- Context: High-level bounded business domain (e.g., Inventory, Order).
- Aggregate: Consistency boundary within a context (e.g., Order, StockReservation).
- Event Type Format: `<Context>.<Aggregate>.<PastTense>` ensuring semantic clarity and consumer filtering.
- Outbox: Transactional table capturing domain events before async publish for guaranteed at-least-once delivery.
- Ledger: Append-only double-entry style record ensuring financial/points integrity with reversible compensations.
- SLO: Target user-facing performance or reliability objective (e.g., Checkout p95 < 1200ms).
- Residual Risk: Accepted remaining risk after mitigations, documented with re-evaluation date.
- Apply Enterprise Architecture principles: Standardized tech stack, layered architecture, event-driven design, resilience patterns based on [Enterprise Java Application Architecture (Spring Boot / Java 21 Edition)](./enterprise-architecture-spring-en.md)

## 2. High-Level Architecture

- Backend: Java 21, Spring Boot 3.5.x microservices.
- Frontend: Next.js + TypeScript (SSR / ISR).
- Messaging: Azure Service Bus (business events / commands), Event Hub (analytics / behavioral logs). Local dev: RabbitMQ (NO broker‑specific headers).
- Storage: PostgreSQL / Redis / Azure Blob / Azure Cognitive Search or OpenSearch / Key Vault / InfluxDB or Azure Data Explorer (time series) / Synapse (analytics).
- Identity & AuthZ: Azure Entra ID + RS256 JWT (JWKS). RBAC now, ABAC extensible later.
- Observability: OpenTelemetry tracing + Micrometer metrics + structured JSON logging + Prometheus + Grafana. Golden Signals + domain KPIs defined.

## 3. Bounded Contexts & Representative Events

| Context | Primary Responsibility | Out of Scope | Representative Events (type) |
| --- | --- | --- | --- |
| Identity | Authentication / MFA / Tokens | Rich customer profile management | `Identity.User.Created` |
| User | Customer & staff profiles / RBAC | Token issuance | `User.Profile.Updated` |
| Catalog | Products / model year / attributes / bundles | Inventory quantity | `Catalog.Product.Published` |
| Inventory | Stock / reservation / safety stock / allocation TTL | Price calculation | `Inventory.Stock.Reserved` `Inventory.Stock.Released` |
| PricingPromotion | Price / tax / coupon evaluation | Point expiration | `Pricing.Coupon.Applied` |
| Cart | Cart CRUD / quote calc | Payment authorization | `Cart.Cart.CheckedOut` |
| Order | Order lifecycle / partial shipment / pre-order | Payment gateway comms | `Order.Order.Created` `Order.Order.ShipmentPartiallyFulfilled` |
| Payment | Authorization / capture / composite payments | Cart state mutation | `Payment.Payment.Authorized` |
| FulfillmentDelivery | Shipment instruction / warehouse selection / pickup | Core allocation logic | `Fulfillment.Shipment.Created` |
| ReturnsRMA | Returns / exchanges / size exchange / RMA | Refund execution details | `Return.RMA.Created` |
| RentalService | Rental / tuning reservation | Standard inventory replenishment | `Rental.Rental.Reserved` |
| LoyaltyPoints | Points accrual / expiration / tiers | Coupon logic | `Loyalty.Points.Accrued` |
| CouponCampaign | Coupon & campaign issuance / constraints | Point balance mgmt | `Campaign.Coupon.Issued` |
| RecommendationAI | Recommendations / sizing / resort info | Inventory finalization | `Recommendation.Model.InferenceLogged` |
| Search | Faceted & full-text indexing | Price logic | `Search.Index.ProductIndexed` |
| Notification | Email / Push / Webhook / retry / DLQ | Business rule origination | `Notification.Message.Delivered` |
| SupportCase | Support triage / quality issue / return intake | Pricing / inventory updates | `Support.Case.Opened` |
| Analytics | KPI / demand forecasting / behavior aggregation | Online transactions | `Analytics.Metric.Computed` |
| LoggingAudit | Audit + security events | Business domain logic | `Audit.Security.EventLogged` |

## 4. API & Event Contract Policies

- REST Path: `/api/v{major}/{resource}` (e.g. `/api/v1/orders`). Increment major ONLY for breaking changes.
- Errors: RFC7807 `application/problem+json`: `type`, `title`, `status`, `detail`, `traceId`.
- Pagination: Use either `limit` (≤100) + cursor OR `page`/`size` consistently.
- Idempotency: Mutating endpoints (e.g. POST /orders, POST /payments) require `Idempotency-Key` header (Redis TTL 30m). Store request hash + status + response snippet.
- Concurrency: ETag + `If-Match` for optimistic control.
- Event Naming: `<Context>.<Aggregate>.<PastTense>`; NO destructive evolution. Backward compat: only additive optional fields; NEVER remove or change semantics.
- Event Envelope (REQUIRED): `id`, `type`, `occurred_at` (ISO8601 UTC), `producer`, `schema_version`, `correlation_id`, `trace_id`.
- Event Signing: External-facing events include `X-Event-Signature: HMAC-SHA256` and `X-Event-Key-Id` (active key id for rotation). Reject unknown key id.
- Dead Letter: After 5 failures → DLQ + alert. DLQ processing = retry OR compensating action per runbook.

## 5. Data Management & Consistency

- Database Per Service. NO cross-schema joins. Use projections / subscribers.
- Transactional Outbox → async publish (CDC future-ready).
- Inventory Reservation Lifecycle: Reserve (short TTL) → Confirm (order final) → Release (timeout/ cancel).
- Read Optimization: Search & Analytics maintain denormalized projections.
- Points & Payments: Ledger (double-entry style) with reversal events (negative compensations) for rollbacks.
- Personal Data Deletion: Logical delete → async anonymize job → re-index search.

## 6. Resilience & Fault Tolerance

- Retries: Network / 429 / 5xx (excluding payment finalization) with exponential backoff (100ms, 300ms, 700ms). Include jitter.
- Circuit Breaker: 60s rolling window, failure rate >10% → Open 30s → Half-Open (3 probes) → Close on success threshold.
- Timeouts: External calls ≈ p95*1.5 (Payment ≤3s, Shipping ≤2s). Fail fast + fallback.
- Bulkhead Isolation: Dedicated thread pools or clients for Payment / Shipping / Notification.
- Fallbacks: Recommendation failure → popular products; Inventory detail failure → cached snapshot + "verification needed" label.
- Chaos Engineering: Monthly scenarios (payment latency spike, inventory DB read timeout, Service Bus delivery delay).

## 7. Security & Compliance

- JWT: RS256; validate `aud`, `iss`, `exp`, `scope`, `sub`; roles claim = `roles`.
- RBAC Roles: `customer`, `staff`, `admin`, `support` (future ABAC for warehouse / brand).
- PII Masking: Log hashed `userId`, never raw name / phone / email / address. Use structured logging fields.
- Secrets: Azure Key Vault + Managed Identity. NO long-lived secrets in local `.env` committed.
- Secret Rotation: Signing/encryption keys rotated at least every 180 days; emergency rotation (<4h) runbook (add new key, dual sign window, revoke old, purge caches).
- Event Integrity: Reject & metric-count signature mismatches (WARN log + counter increment).
- Data Classification: `PII`, `SENSITIVE_ORDER`, `PUBLIC`. Enforce TLS1.2+ in transit, TDE at rest.
- Audit Log Fields: `actor`, `action`, `resource_type`, `resource_id`, `before_hash`, `after_hash`, `ip`, `trace_id`, `occurred_at`.
- Account Deletion: Expire points → retain anonymized order aggregates → purge personal attributes → re-index.
- Abuse / Bot Protection: Rate limiting + (future) CAPTCHA + lockout after consecutive auth failures.

## 8. Observability (Logging / Metrics / Tracing / Alerting)

- Logging: One-line JSON: `ts level service traceId spanId userId msg` (hash where applicable).
- Logging Hash Detail: `userId` and any PII-derived surrogate MUST be salted & non-reversible; never log raw email/phone/address.
- Tracing: 100% sample for checkout/payment, 10% baseline elsewhere. Propagate correlation over HTTP + Service Bus.
- Metrics Naming: `domain.entity.metric` e.g. `order.payment.authorization_failure_rate`.
- Key Domain Metrics Examples:
  - `cart.abandonment.rate`, `inventory.reservation.latency.p95`, `order.checkout.latency.p95`, `payment.authorization.failure_rate`, `fulfillment.partial_shipment.rate`, `return.rma.cycle_time.p95`, `loyalty.point.expiration.job_duration`, `event.order_to_inventory_update.latency.p95`.
- Initial Alert Thresholds (tune iteratively): Checkout p95 >1.2s (5m); Payment failure rate >2% (10m); Inventory sync lag p95 >5s; Order creation error rate >1%; DLQ size >50.

## 9. Performance & Scaling

- Targets: Search p95 <800ms; Checkout p95 <1200ms; Internal APIs p99 <1500ms.
- IDs: ULID for time-order & distributed uniqueness.
- Peak Capacity Rehearsal: 1.5x projected peak via k6/Gatling; release gated by SLO success.
- Capacity Dashboards: Track QPS, message throughput, concurrent sessions, DB connections.

## 10. Caching / Search / Recommendation

- Redis Key Conventions: `cart:{userId}`, `inventory:sku:{skuId}`, `coupon:rule:{code}`, `points:balance:{userId}`.
- TTL Guidelines: Catalog 300s; Inventory 5–15s; Coupon rules 600s; Recommendations 300s.
- Invalidation Triggers: `Inventory.Stock.Reserved|Released|Adjusted`, price update, coupon deactivation.
- Recommendation Fallback Order: Behavioral → Popular (7-day moving) → Curated static list.
- Eviction Strategy: Prefer lazy expiration + explicit invalidation; avoid write-through for volatile inventory but allow write-through for stable catalog metadata.

## 11. Release & Feature Flags

- Prefixes: Feature `FEAT_<CONTEXT>_*`, Ops-relaxation `OPS_<CONTEXT>_*`, Safety cutoff `SAFE_<CONTEXT>_*`.
- Progressive Rollout: 1% →10% →25% →50% →100% gated by error/failure/latency KPIs.
- Rollback: Flag off <1m; Blue-Green revert <5m; Migrations forward-only + prepped rollback script (compensation or shadow tables).
- Flag Metrics Requirement: Each new flag defines at least one leading technical (latency/error/DLQ growth) and one business (conversion/abandonment) indicator with dashboard panel IDs.

## 12. Test Strategy

- Layers: Unit / Component / Contract (REST + Event) / Integration / E2E / Performance / Chaos / Security (SAST & DAST).
- Contract Tests: Consumer-driven (Pact) & event schema backward compatibility gate in CI.
- Performance: k6 scripts (search, checkout, inventory reservation) with SLO thresholds enforced pre-merge.
- Chaos: Monthly (payment +30% latency injection, inventory DB read timeout, Service Bus lag).
- Idempotency & Concurrency: Duplicate POST + simultaneous update collision tests mandatory.

## 13. Incident Response & Operations

- Severity: SEV1 = Checkout outage; SEV2 = Inventory sync lag; SEV3 = Notification delay.
- Runbook Elements: Impact scope / recent deploy / suspect events / workaround / flag actions / evidence capture.
- Postmortem (≤72h): Root cause (tech + org), timeline, detection gap, SMART preventive actions.

## 14. Frontend Integration (Next.js)

- API Errors: Parse Problem+JSON; user-safe messages + support escalation path.
- SSR / ISR: Product detail ISR 300s; landing pages static; inventory & price refreshed client-side.
- Error Boundaries: Payment exceptions → retry guidance + contact CTA.
- Accessibility: WAI-ARIA for key flows; visible validation; skeleton + optimistic cart UI.

## 15. Infrastructure & Deployment (Azure)

- Execution: AKS (high-traffic) / Container Apps (low-frequency ancillary).
- IaC: Bicep or Terraform. Pull request plan + drift check in CI.
- Service Bus: Topic naming `domain.context.v1`, subscription = `consumer-role`.
- API Management: Rate limiting, request validation, version routing.
- Key Vault: Central secrets / certs / signing keys.
- App Configuration: Feature flags & runtime config (local env fallback only).
- Monitoring: Azure Monitor + Log Analytics → Grafana integration.

## 16. Governance & Versioning

- API Versioning: Major only for breaking changes; deprecate with header; 6-month overlap.
- Schema Evolution: CI gate forbids removing required fields or changing types; additive optional only.
- Dependency Hygiene: Weekly SCA review; CVSS ≥7.0 patched ≤72h.
- Architectural Review: Quarterly (KPIs / cost / risk) with tracked action items.

## 17. Typical Anti-Patterns (Avoid)

- Synchronous call chains >3 services.
- Shared database or cross-service schema reads.
- Giant “God” events with unrelated fields.
- Unlimited retries causing cascading failures.
- Cache TTL=0 oscillation & ad-hoc invalidation.
- Missing audit logs blocking forensic reconstruction.

## 18. Quick Reference

- Build all: `./mvnw -q -T 4C clean package`
- Run service: `../../mvnw spring-boot:run`
- Docker up: `docker compose up -d`
- Rebuild single: `docker compose build <service> && docker compose up -d <service>`
- Tail logs: `docker compose logs -f <service>`
- Module tests: `./mvnw -q -pl :<artifactId> -am test`
- Perf (example): `k6 run perf/checkout.js`

## 19. Copilot Generation Rules (MANDATORY)

1. Ambiguous requirements → produce clarifying question list first; do NOT guess large code blocks.
2. New endpoint: explicitly justify auth/authz, idempotency, versioning, error model compliance.
3. Breaking change (API/event/schema) → require PR template fields: Impact / Migration / Rollback / Backward Compatibility validation.
4. Outbox awareness: Any transactional state change needing external publication MUST mention Outbox pattern or justify omission.
5. New metric: Provide purpose → actionable behavior → name → validation steps.
6. Security: Never output secrets or raw PII. If unavoidable (test stub), instruct masking strategy.
7. Performance risk (complexity ↑): Include Big-O & resource impact estimate.
8. Idempotent API: Describe key design, storage TTL, retry semantics.
9. Cache usage proposal: Include key pattern, TTL, invalidation triggers.
10. Recommendation/AI: Always feature-flag (`FEAT_RECO_*`) + deterministic fallback path.
11. Event contract changes: State backward compatibility reasoning & schema version update logic.
12. Logging additions: Must specify structure & redaction rules.
13. Observability changes: Provide sample queries or metric names for validation.
14. Feature flag intro: Include rollout plan + rollback path + metrics to watch.
15. Data model changes: Mention migration strategy & rollback/forward-only constraints.
16. External API integration: Document timeout, retry, circuit breaker, fallback.
17. Test additions: Map each to risk mitigated (e.g., idempotency, schema drift, concurrency).
18. Multi-region or future cross-border change: Mention data residency & latency impacts.
19. If guideline conflict arises: State trade-offs, prefer security & data integrity.

## 20. Dependency Version Grounding & Latest Library Usage (MANDATORY)

Goal: Ensure generated code consistently uses the most up-to-date, security‑patched, policy‑approved library versions across primary ecosystems (Java/Maven, Node.js/TypeScript, Frontend) while preserving reproducibility and rollback safety.

### 20.1 Core Principles

- Single Source of Truth: Centralized version declarations (Maven BOM / pnpm lock / requirements lock) – never scattered hard-coded versions.
- Fast Update Loop: Automated weekly snapshot + event-driven (security advisory) updates.
- Reproducibility: Each snapshot is date‑stamped; production deploys use pinned versions, not floating ranges.
- Security First: Patch CVSS ≥7.0 within 72h (aligns Section 16). Block merges if vulnerable version present.
- Explicit Exceptions: Any deviation from “latest approved” requires documented rationale, risk, expiry review date.

### 20.2 File & Directory Conventions

| Purpose | Java | JavaScript/TypeScript | Notes |
| --- | --- | --- | --- |
| Central version control | `bom/pom.xml` (dependencyManagement) | `package.json` (exact versions) + `pnpm-lock.yaml` / `package-lock.json` | Pin exact versions (no `^` / `~`). |
| Snapshot human report | `LATEST_DEPENDENCIES.md` | same file | Generated by script; includes date + diff summary. |
| Machine snapshot | `dependency-versions.properties` | N/A | For tooling / lint rules. |
| Update automation script | `scripts/update-deps.sh` | same script (adds npm/pnpm step) | One script orchestrates all ecosystems. |
| Renovation config | `.github/renovate.json` | same | Or Dependabot if preferred. |
| Security ignore (temp) | `SECURITY_EXCEPTIONS.md` | same | Mandatory expiry + mitigation plan. |

### 20.3 Maven Grounding Rules

- Always import the project BOM first; dependencies omit `<version>` unless intentionally overriding (override must cite reason in PR).
- Properties block houses high-churn libs (LLM SDKs, test frameworks). Low-churn (JDK, Spring Boot parent) still centralized for uniformity.
- Disallow: version ranges (`[1.0,)`), `LATEST`, `RELEASE`, `-SNAPSHOT` in production scopes.
- CI Gate Commands:
  - `mvn -q versions:display-dependency-updates` (informational; non-zero exit if critical patch available >72h unmerged).
  - `mvn -q dependency:tree -Dverbose` scanned for conflicts; fail if multiple major versions of the same groupId.
  - `mvn -q org.owasp:dependency-check-maven:check` fail on CVSS ≥7.0 unless exception documented.

### 20.4 JavaScript/TypeScript Grounding

- Use `pnpm` preferred (dedupe efficiency); else npm.
- Lockfile MUST be committed; Copilot should never edit lock file manually—only via package manager commands.
- Disallow caret (`^`) / tilde (`~`) for runtime deps; allowed only in dev tools if semver guarantees are required (and explicitly documented).
- Security: `npm audit --omit dev` (prod focus) integrated; high severity unresolved >72h = PR block.

### 20.5 Update Workflow (Automation)

1. Scheduled (weekly) job runs `scripts/update-deps.sh` → regenerates snapshot files.
2. Renovate (or Dependabot) raises focused PRs (grouped by logical domain: Observability, LLM, Spring, Frontend build, Test).
3. CI executes: compile/build, unit tests, contract tests, security scan, license scan.
4. Breaking API detection (Java): compile diff; (OpenAPI) schema diff; (Events) JSON schema backward compat.
5. On success auto-merge for patch/minor (non-0.x). Manual review required for major or any 0.x bump.

### 20.6 Prompt Grounding Instructions (Copilot Usage)

Before requesting code generation that introduces or changes dependencies:

1. Open `bom/pom.xml`, `LATEST_DEPENDENCIES.md`, and (if JS/Python) the lockfile in the editor.
2. In the prompt, explicitly instruct: “Use only versions declared in BOM / lockfiles; if new, propose addition to central file instead of hard-coding.”
3. Provide target library purpose so Copilot can suggest consolidated grouping (e.g., “Add observability metrics export library; follow BOM pattern”).
4. Reject outputs containing raw version literals not sourced from central definitions; ask for corrected diff referencing property / lock.

Prompt Template Example:

```text
Context: We use a centralized BOM (see open file). Add Redis caching dependency.
Rules: (1) Do NOT hard-code versions. (2) If property missing, propose property name <redis.client.version> with lookup command.
Output: Provide Maven diff (BOM + service module) and explain any transitive exclusions.
```

### 20.7 Scripts (Concept Snippet)

```bash
# scripts/update-deps.sh (excerpt logic idea)
set -euo pipefail
DATE=$(date -u +"%Y-%m-%dT%H:%M:%SZ")
OUT=LATEST_DEPENDENCIES.md
echo "## Dependency Snapshot $DATE" > "$OUT"
echo "### Maven" >> "$OUT"
mvn -q versions:display-dependency-updates | sed 's/^/    /' >> "$OUT"
echo "### Node" >> "$OUT"
pnpm outdated || true
## (Python step removed by policy – focus on Java/JS ecosystems)
```

### 20.8 Validation Gates (CI)

- Fail Conditions:
  - Security: High severity unpatched >72h.
  - Duplicate major versions of same artifact.
  - Direct dependency introduced without central declaration.
  - Lock/BOM drift (local regen required) – detect via checksum of critical files.
- Warn (non-block initially):
  - Library >2 minor versions behind.
  - Stale snapshot (LATEST_DEPENDENCIES.md older than 14 days).

### 20.9 Exception & Risk Handling

- Exception File: `SECURITY_EXCEPTIONS.md` entry with: dependency, vulnerable version, CVE, justification, compensating control, expiry date.
- PR must link to ticket referencing removal plan.
- Auto-reminder CI job comments 7 days before expiry.

### 20.10 Metrics & Observability

- `dependency.update.lead_time.days` (PR merge time - advisory publish time).
- `dependency.outdated.count` (per category: critical / normal).
- `dependency.security.exception.active` gauge.
- Alerts: lead_time p95 >7d or outdated.count > threshold triggers governance review.

### 20.11 Prohibited Practices

- Hard-coded version strings in service module POMs (except BOM).
- Using `SNAPSHOT` or `alpha`/`beta`/`rc` in production dependencies without approved exception.
- Adding a dependency by editing multiple modules instead of central BOM.
- Force-resolving transitive versions via dependencyManagement without documenting reason.

### 20.12 Cross-Section References

- Section 16 (Governance & Versioning) – security patch SLA alignment.
- Section 19 (Generation Rules) – add implicit Rule 20: “Dependency changes must cite BOM compliance & validation gates.”

---

Last Updated: 2025-09-22
