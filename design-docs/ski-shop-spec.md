# Ski Shop E-commerce Platform Design Specification

## Technology Stack (Legacy Placeholder - Use Canonical Below)

To ground the platform we adopt a cohesive stack that balances peak-season resilience, Azure alignment, and rapid developer feedback.
Java 21 with Spring Boot 3.5.6 anchors backend services, unlocking virtual threads and AOT-friendly builds for CPU efficiency.
Next.js with TypeScript powers SSR/ISR storefront and staff consoles, combining composable UI primitives with strong typing.
Containerized workloads run with Docker Compose locally and AKS in production, while GitHub Actions standardizes build, security, and policy gates.
Observability, security, and data governance lean on Azure-native services augmented by open-source tooling, ensuring compliance without locking us into brittle vendor specifics.

Summary notes:

- Java/Spring microservices and TypeScript/Next.js frontends are tuned for seasonal demand spikes.
- Docker Compose underpins local parity; AKS and GitHub Actions deliver governed cloud releases.
- Azure-native observability and security services complement open tooling to protect portability.

### Backend (Generated)

Backend services are organized by bounded context, each packaged as an independent Spring Boot microservice with its own PostgreSQL schema and targeted Redis caches for session and reservation hot paths.
Inter-service communication favors async Azure Service Bus topics with strict event envelopes, while synchronous calls use REST with OpenAPI-first contracts and problem+json errors.
Resilience4j policies, Micrometer metrics, and OpenTelemetry traces are baked into the shared platform starter, ensuring golden-signal visibility and chaos-test readiness.
Build reproducibility flows from Maven BOM governance, container image hardening, and automated dependency hygiene gates, allowing safe, frequent releases even under peak seasonal pressure.

Summary notes:

- Domain-aligned services own their data and communicate via envelope-validated Service Bus events.
- Shared starters wire resilience, telemetry, and policy enforcement into every deployment unit.
- Dependency governance and hardened images preserve release velocity without sacrificing compliance.

| Aspect | Selection | Rationale |
| --- | --- | --- |
| Primary language | Java 21 (LTS) | Virtual threads, pattern matching, and structured concurrency optimize throughput. |
| Framework | Spring Boot 3.5.6 | Mature ecosystem with security autoconfig, AOT support, and Micrometer integration. |
| Build tool | Maven with shared BOM | Centralizes version control, enforces CVE SLAs, and simplifies service onboarding. |
| Messaging | Azure Service Bus topics, Event Hubs | Separates business workflows from analytics telemetry with managed scaling. |
| Persistence | PostgreSQL per service, Redis 7.2 caches | Guarantees aggregate integrity while serving low-latency reads and rate limits. |
| API contract | springdoc OpenAPI + Pact tests | Maintains consumer-driven agreements and CI drift detection. |
| Resilience | Resilience4j, retry/circuit policies | Implements standardized backoff, jitter, and bulkhead isolation. |
| Observability | OpenTelemetry, Micrometer, Azure Monitor | Provides unified traces, metrics, and logs for root-cause isolation. |

### Frontend (Generated)

Customer and staff experiences share a Next.js 14 foundation with TypeScript strict mode, enabling SSR/ISR for SEO-critical storefront pages while delivering interactive admin consoles through client-side islands.
Design is standardized with Tailwind CSS, Headless UI, and a curated component library validated via Storybook and automated accessibility checks.
React Query orchestrates data fetching with optimistic updates, cache invalidation hooks, and correlation ID propagation.
Testing spans Jest, Testing Library, Playwright, and axe-core, while feature flags from Azure App Configuration guard progressive rollout.
This blend secures fast perceived performance, inclusive design, and adaptable authoring for merchandising teams.

Summary notes:

- Next.js SSR/ISR keeps product discovery fast while supporting dynamic staff workflows.
- Component library and accessibility tooling enforce WCAG compliance across devices.
- Typed data access layers pair with feature flags for controlled experimentation.

| Aspect | Selection | Rationale |
| --- | --- | --- |
| Framework | Next.js 14 / React 18 | Supports hybrid SSR/ISR, routing, and edge-friendly deployments. |
| Language | TypeScript (strict) | Enables contract-safe client SDKs and shared domain models. |
| Styling | Tailwind CSS, Headless UI, Radix Primitives | Accelerates responsive, accessible UI composition. |
| State/data | React Query, Zustand | Manages cache lifecycles, background refresh, and optimistic updates. |
| Testing | Jest, Testing Library, Playwright, axe-core | Covers unit, component, e2e, and accessibility regression cases. |
| Build/deploy | Turborepo, Vercel/ASWA adapters | Optimizes CI caching and allows per-route deployment strategies. |
| Internationalization | next-intl, Lingui | Streamlines Japanese-first delivery with future multilingual expansion. |
| Monitoring | Azure Application Insights, Web Vitals | Tracks client performance budgets and user journeys. |

#### Microservice Inventory

Microservice boundaries align with the requirement JSON, pairing each bounded context with an independent deployment slice, database schema, and messaging contract.
Services expose inward-facing REST or gRPC APIs and publish past-tense events on Azure Service Bus topics with schema-registry validation.
Aggregates enforce transactional integrity locally while relying on the Outbox pattern for downstream propagation, ensuring business flows remain resilient to transient broker interruptions.
The inventory below summarizes responsibilities, state ownership, and non-functional focus areas so cross-functional teams can reason about dependencies, release blast radius, and observability needs during peak season.

Summary notes:

- Every bounded context maps to a deployable unit with isolated persistence and outbox publishing.
- Event taxonomy follows `<Context>.<Aggregate>.<PastTense>` to protect backward compatibility.
- NFR tags highlight latency, availability, or compliance hotspots for capacity planning.

| Service | Core Responsibilities | Primary Data Store | Key Events | NFR Focus |
| --- | --- | --- | --- | --- |
| Authentication Service | Token issuance, refresh, MFA enrollment, session revocation | PostgreSQL (auth), Azure Key Vault | Identity.User.Created, Identity.User.SessionRevoked | Availability, security |
| User Management Service | Profile CRUD, role assignment, audit trail, staff impersonation guardrails | PostgreSQL (user), Redis (profiles cache) | User.Profile.Updated, User.Role.Assigned | Data integrity, auditability |
| Inventory Management Service | Stock ledger, reservation TTL, safety stock, bundle availability | PostgreSQL (inventory), Redis (stock cache) | Inventory.Stock.Reserved, Inventory.Stock.Released | Low latency, consistency |
| Sales Management Service | Order orchestration, procurement linkage, shipment state transitions | PostgreSQL (sales), Outbox table | Order.Order.Created, Order.Order.ShipmentPartiallyFulfilled | Transactional integrity |
| Payment Cart Service | Cart lifecycle, checkout orchestration, multi-tender calculation | PostgreSQL (cart), Redis (session), Azure Blob (receipts) | Cart.Cart.CheckedOut, Payment.Payment.Authorized | Latency, idempotency |
| Point Service | Tier evaluation, accrual, expiration jobs, ledger accounting | PostgreSQL (points), Redis (balances) | Loyalty.Points.Accrued, Loyalty.Points.Expired | Financial accuracy |
| Coupon Service | Issuance, combinability rules, usage tracking, A/B targeting | PostgreSQL (coupon), Redis (rule cache) | Campaign.Coupon.Issued, Campaign.Coupon.Redeemed | Rule evaluation speed |
| AI Advise Service | Recommendations, sizing guidance, resort insights via vector search | PostgreSQL (features), Cognitive Search, Azure OpenAI vector index | Recommendation.Model.InferenceLogged | Personalization quality |
| Delivery Service | Shipment creation, carrier integration, pickup workflow, routing | PostgreSQL (delivery), Redis (shipment cache) | Fulfillment.Shipment.Created, Fulfillment.Shipment.Delivered | External integration reliability |
| Support Service | RMA intake, defect triage, AI-assisted responses, restock validation | PostgreSQL (support), Azure Blob (attachments) | Return.RMA.Created, Support.Case.Opened | SLA adherence |
| Frontend Service (BFF) | Edge caching, API aggregation, session validation for Next.js | Redis (edge cache) | Frontend.Session.Invalidated | Latency, zero trust |
| Search/Recommendation Service | Full-text indexing, facet computation, popularity ranking | Azure Cognitive Search, Redis (query cache) | Search.Index.ProductIndexed | Query responsiveness |
| Notification Service | Email/push/webhook delivery, retries, DLQ management | PostgreSQL (notification), Azure Storage Queue DLQ | Notification.Message.Delivered, Notification.Message.DeadLettered | Delivery success rate |
| Analytics Service | KPI aggregation, demand forecasting, seasonal dashboards | Azure Synapse, Data Explorer | Analytics.Metric.Computed | Data freshness |
| Logging & Audit Service | Immutable audit ledger, security anomaly detection, retention | PostgreSQL (audit), Azure Data Explorer | Audit.Security.EventLogged | Compliance, retention |

## Technology Stack

The canonical stack harmonizes curated frameworks with Azure-first services to maintain compliance and operational resilience.
Platform services share hardened base images, pinned dependencies, and IaC-managed configuration so upgrades flow consistently from dev to prod.
Messaging design cleanly separates transactional and analytical pipelines, while caching, search, and storage targets align with data residency and encryption mandates.
Observability is opinionated: traces, metrics, and logs land in Azure Monitor, Grafana, and Log Analytics via OpenTelemetry exporters.
This unified backbone lets teams focus on domain logic while governance tooling watches SLOs, capacity triggers, and supply-chain fidelity.

Summary notes:

- Hardened baselines and IaC keep environments reproducible and auditable.
- Messaging, cache, and storage tiers reflect data classification and residency rules.
- Observability defaults guarantee that reliability signals reach operators quickly.

### Backend (Canonical Generated Section)

The backend platform module packages shared starters, parent POMs, and policy libraries so teams inherit security, tracing, and messaging conventions automatically.
Every service ships with the same CI templates, Resilience4j defaults, and Outbox publisher, reducing cognitive load when spinning up new bounded contexts.
Virtual-thread friendly configurations, ULID identifiers, and Liquibase-based migrations balance throughput with traceability.
Cross-cutting modules expose WebClient and Feign wrappers with consistent timeout and retry envelopes, while contract testing toolchains detect drift before deployment.
The result is a runway where domain-focused developers can concentrate on business logic while governance tooling enforces guardrails.

Summary notes:

- Service starters deliver mandatory security, observability, and messaging wiring.
- Build and migration standards accelerate new service creation and keep schema drift visible.
- Client libraries apply consistent timeout, retry, and circuit breaker envelopes.

- **Primary Language**: Java 21 (LTS) with Loom-ready configurations for I/O heavy workloads.
- **Primary Framework**: Spring Boot 3.5.6 with platform starter enabling security, tracing, and outbox publishing.
- **Build Tool**: Maven with centralized BOM, Enforcer, and OWASP dependency-check gating CVE exposure.
- **API Documentation**: springdoc-openapi 2, ReDoc bundles, and Stoplight mock servers for stakeholder reviews.
- **Testing Stack**:
  - JUnit 5, Mockito, and AssertJ for unit and slice coverage.
  - Testcontainers (PostgreSQL, Redis, RabbitMQ) for integration fidelity, with Azure Service Bus scenarios validated against shared sandbox namespaces.
  - Pact and Spring Cloud Contract for consumer/provider verification.
  - Gatling and k6 load harnesses to validate checkout and inventory SLOs.
- **Data Access Libraries**:
  - Spring Data JPA with record projections and ULID identifiers.
  - QueryDSL for complex catalog filters and reporting extracts.
  - Liquibase migrations with checksum enforcement and forward-only scripts.
- **Messaging Layer**: Azure Service Bus topics/queues via Spring Cloud Stream and Event Hubs for behavioral analytics.
- **Resilience / Integration Libraries**:
  - Resilience4j (retry, circuit breaker, bulkhead, rate limiter) with opinionated defaults.
  - Spring Cloud OpenFeign and WebClient wrappers enforcing timeout budgets.
  - ToxiProxy-based chaos harness baked into integration suites.
- **Observability / Monitoring**:
  - Micrometer with Azure Monitor and Prometheus exporters.
  - OpenTelemetry Java agent for traces, baggage, and log correlation.
  - Structured JSON logging through Logback and logstash-encoder.

### Frontend (Canonical Generated Section)

The frontend platform embraces a Turborepo-managed mono-repo that houses shared design tokens, hooks, and generated API clients for both customer and staff apps.
Next.js routing blends static generation for marketing pages with server actions and edge middleware for authenticated flows, while SWR fallbacks keep caches responsive offline.
Strict TypeScript, ESLint, and Prettier rules enforce code quality, and Storybook documentation doubles as a contract between design, engineering, and QA.
Runtime configuration relies on Azure App Configuration and Key Vault-backed secrets, ensuring feature flags and endpoints stay synchronized across environments.
Automated Lighthouse checks and web vitals telemetry feed Application Insights dashboards so UX teams can monitor page experience budgets continuously.

Summary notes:

- Turborepo keeps shared UI packages aligned and accelerates multi-app development.
- Hybrid rendering strategies protect SEO while supporting authenticated speed.
- Tooling and telemetry enforce accessibility, performance, and localization standards.

- **Framework**: Next.js 14 with React Server Components and edge runtime options.
- **Language**: TypeScript 5.x running in strict mode with incremental builds.
- **State Management**:
  - React Query for server state, caching, and optimistic updates.
  - Zustand for lightweight client state in admin consoles.
  - RxJS streams powering live telemetry tiles.
- **UI / Styling**:
  - Tailwind CSS with design tokens passed through CSS variables.
  - Headless UI and Radix primitives for accessible compositions.
  - Storybook 8 with design review add-ons.
- **API Integration Clients**:
  - OpenAPI-generated REST clients validated by zod schemas.
  - GraphQL Code Generator (future analytics endpoints).
  - WebSocket hooks for live inventory updates via SignalR-compatible gateway.
- **Testing Tools**:
  - Jest and Testing Library for unit and component coverage.
  - Playwright for multi-browser E2E flows.
  - Cypress component tests for merchandising workflows.
  - axe-core and pa11y CI for accessibility scanning.
- **Internationalization**: next-intl with Azure Localization pipeline delivering Japanese baseline and future English/Chinese packs.
- **Admin Interface**:
  - Role-aware layouts integrated with Entra ID scopes.
  - Audit logging for sensitive configuration mutations.
  - Offline-ready PWA shell for in-store tablets and pop-up kiosks.

### Data Store

The data tier combines proven relational stores with specialized services to respect domain isolation, classification, and analytical aspirations.
Each microservice owns a dedicated PostgreSQL 16 flexible server with read replicas sized for peak checkout and reservation spikes.
Redis 7.2 handles sessions, carts, throttling, and short-lived reservations, with namespaced keys that embed trace identifiers for observability.
Azure Cognitive Search indexes catalog metadata, while Azure Blob Storage manages product imagery, RMA attachments, and tuning photos under lifecycle policies.
Synapse and Data Explorer consume CDC streams for trend analytics, and Key Vault secures credentials, signing keys, and secret rotation workflows.

Summary notes:

- Database-per-service enforces aggregate isolation and simplifies compliance audits.
- Redis and search services deliver low-latency reads without compromising integrity.
- Analytics pipelines remain decoupled through CDC into Synapse and Data Explorer.

- **PostgreSQL 16**: Primary system of record per service with PITR and ULID identifiers.
- **Redis 7.2**: Rate limiting, session storage, cart snapshots, and reservation holding pen.
- **Azure Cognitive Search**: Multi-language catalog indexing with synonym maps and scoring profiles.
- **Azure Blob Storage**: Durable object store for media, documents, and signed contracts with lifecycle tiers.
- **Azure Synapse Analytics**: Curated data warehouse for revenue, demand, and customer segmentation reporting.
- **Azure Data Explorer**: Time-series telemetry, inventory movement, and observability correlation.
- **Azure Key Vault**: Central secret, certificate, and signing key custody with managed identity access.

### Infrastructure

The infrastructure blueprint spans local, pre-production, and production tiers orchestrated through Terraform and GitOps automation.
Docker Compose and Azurite deliver rapid local feedback using the same container images destined for AKS clusters.
Lower environments run on cost-optimized AKS node pools with spot instances, while production relies on multi-AZ pools with surge upgrades and node image auto-updates.
GitHub Actions build hardened OCI images, push them to Azure Container Registry, and FluxCD reconciles manifests into each cluster via progressive delivery policies.
Ingress traffic flows through Azure Front Door, WAF, and API Management before hitting service pods, enforcing consistent routing, security, and observability headers end to end.

Summary notes:

- Terraform and FluxCD keep clusters declarative and prevent config drift.
- Node pool sizing and topology vary by tier to balance cost and resilience.
- Front Door, WAF, and APIM provide defense-in-depth and consistent telemetry.

#### Environment Matrix (Generated)

Environment staging follows a four-tier strategy so features mature progressively while telemetry baselines accumulate.
Each tier inherits manifests from the GitOps repo but overrides scale, secrets, and integration endpoints through environment overlays.
Observability remains consistent; sampling ratios differ per tier yet traces, metrics, and logs feed identical schemas for swift comparison.

Summary notes:

- Four-tier progression (dev → test → stage → prod) tightens safety nets before release.
- GitOps overlays isolate credentials and external integration endpoints per tier.
- Observability tooling stays uniform, enabling apples-to-apples performance reviews.

| Environment | Compute | Data Stores | Messaging | Observability | Notes |
| --- | --- | --- | --- | --- | --- |
| Dev | Developer laptops with Docker Compose, optional AKS dev namespace | Containerized PostgreSQL/Redis, Azurite, OpenSearch dev container mirroring Cognitive Search schema | Dockerized RabbitMQ (Service Bus parity) plus shared Azure Service Bus sandbox namespace | Local OpenTelemetry Collector → Grafana Tempo/Loki, console logs | Ephemeral data sets, feature flags default to experimental; OAuth/JWT/CSRF enforcement toggleable via local `SAFE_AUTH_ENFORCEMENT` flag. |
| Test | AKS dev cluster (Standard_D4ds_v5, AZ-aware) | Azure Database for PostgreSQL Flexible Server (burstable), Redis Enterprise dev tier | Azure Service Bus Standard namespace, Event Hubs Basic | Azure Monitor workspace (dev), Grafana dashboards with higher sampling | Integration & contract testing with synthetic identities |
| Stage | AKS stage cluster (Standard_D8ds_v5, multi-AZ) | PostgreSQL Flexible Server general purpose, Redis Enterprise premium cache | Azure Service Bus Premium with geo-redundant pair, Event Hubs Standard | Azure Monitor (stage), Application Insights, Log Analytics | Prod-parity smoke, load, and chaos rehearsals |
| Prod | AKS production cluster (Standard_D16ds_v5, multi-AZ + autoscale) | PostgreSQL Flexible Server business-critical, Redis Enterprise high-availability | Azure Service Bus Premium geo-disaster recovery, Event Hubs Dedicated partition | Azure Monitor (prod), Managed Grafana, Dynatrace/Splunk integration | 24/7 operations, SLO enforcement, blue/green rollout |

#### CI/CD Pipeline Components

Automation pipelines enforce supply-chain integrity and staged deployments across services and frontends.
GitHub Actions drives builds, while reusable workflows publish SBOMs, run security scans, and trigger FluxCD image update automation.
Promotion between environments requires signed attestations and change-advisory approval synced with ServiceNow tickets.

Summary notes:

- Pipeline stages bundle build, security, compliance, and deployment gates.
- SBOMs and attestations satisfy supply-chain integrity requirements.
- Promotions are traceable through ServiceNow change records and Git history.

- **Orchestrator**: GitHub Actions with reusable workflow templates per stack.
- **IaC**: Terraform + Terragrunt modules, FluxCD for cluster reconciliation.
- **Security Scan**: Trivy, Snyk, and OWASP dependency-check with CVE SLAs.
- **Quality Gates**: SonarQube, Checkstyle/ESLint, Pact drift checks, k6 smoke tests.
- **Image Hardening**: Distroless base images, Container Structure Tests, Cosign signatures stored in Rekor.

#### Infrastructure Diagram (Generated)

The diagram below captures the high-level request path and shared services anchoring the platform.
Edge security, API mediation, workloads, and stateful services are segmented to confine blast radius and simplify compliance audits.

Summary notes:

- Front Door and WAF deliver global routing, TLS termination, and threat mitigation.
- API Management centralizes throttling, authZ, and header propagation.
- AKS workloads connect to managed data services through private endpoints only.

```mermaid
flowchart TB
    user[End User / Staff] --> fd[Azure Front Door + WAF]
    fd --> apim[Azure API Management]
    apim --> bff[Frontend BFF Pods]
    apim --> svc[Domain Microservices on AKS]
    bff --> nextjs[Next.js SSR Pods]
    svc --> sb[(Azure Service Bus)]
    svc --> pg[(PostgreSQL Flexible Server)]
    svc --> redis[(Redis Enterprise)]
    svc --> blob[(Azure Blob Storage)]
    svc --> search[(Azure Cognitive Search)]
    svc --> kv[(Azure Key Vault)]
    svc --> synapse[(Azure Synapse / Data Explorer)]
    subgraph Observability
        svc --> otel[OpenTelemetry Collector]
        otel --> monitor[Azure Monitor & Log Analytics]
    end
    classDef data fill:#f2f6ff,stroke:#3751a0,stroke-width:1px;
    class pg,redis,blob,search,sb,synapse,kv data;
```

#### Automation & Governance

Governance guardrails run continuously so infrastructure drift, policy violations, and cost anomalies surface early.
Terraform plans execute in pull requests, FluxCD monitors reconciliation health, and Azure Policy plus Gatekeeper enforce runtime admission controls.
Budgets and tagging standards keep finance stakeholders informed while secrets and keys rotate on predictable cadences.

Summary notes:

- Multiple layers (Terraform, FluxCD, Azure Policy) protect against configuration drift.
- Secrets and signing keys rotate automatically through CI-integrated workflows.
- Cost guardrails trigger alerting long before budget overruns occur.

- **Drift Detection**: Terraform plan/apply with Sentinel checks, FluxCD health alerts streamed into Teams.
- **Policy as Code**: Azure Policy initiatives, Kyverno/Gatekeeper OPA rules for cluster resources.
- **Secrets Distribution**: Azure Key Vault + CSI driver, Managed Identity, and sealed-secrets fallback.
- **Key Rotation Interval**: 180 days standard with 90-day review reminders and emergency rotation playbook.
- **Cost Budget Alerts**: Azure Cost Management budgets feeding Teams and email plus Grafana budget dashboards.

#### Scaling & Capacity

Capacity planning follows seasonal demand forecasts with automated scaling and rehearsal checkpoints.
Horizontal Pod Autoscalers reference CPU, latency, and custom business metrics, while KEDA scales message processors based on queue depth.
Scheduled load tests exercise Black Friday, New Year, and powder-season peaks at 1.5× projected load, with capacity buffers adjusted from results.

Summary notes:

- Autoscaling factors in both technical and business metrics for smarter elasticity.
- KEDA responds to Service Bus load to keep reservation backlogs minimal.
- Seasonal rehearsals recalibrate node pools and buffer percentages ahead of holidays.

- **Autoscaling Signals**: CPU, memory, p95 latency, queue length, and error budgets.
- **Peak Rehearsal Window**: September (pre-season), November (Black Friday), January (mid-season) drills.
- **Capacity Buffer (%)**: 35% headroom in prod during peak, 20% otherwise.
- **Cold Start Mitigation**: Pre-warming pods via scheduled jobs, image pull through ACR cache, and lazy feature toggles.

#### Operational Tooling

Operational readiness integrates human and automated workflows to shorten meantime-to-detect and resolve incidents.
Runbooks, ChatOps channels, and observability dashboards stay linked so on-call engineers can move from alert to triage quickly.
Release and feature-flag operations are cataloged for auditability and rollback confidence.

Summary notes:

- Centralized runbooks and ChatOps streamline incident response.
- Feature management, logging, and dashboarding live in curated repositories.
- Release processes embed audit trails for compliance and postmortems.

- **Runbook Repository**: Ops wiki in GitHub Pages backed by Markdown ADR-style docs.
- **Incident ChatOps**: Microsoft Teams channels with PagerDuty and Grafana incident integration.
- **Feature Flag System**: Azure App Configuration with LaunchDarkly integration for experiments.
- **Release Strategy**: Blue/green by default, with canary for risky changes and instant flag rollback.

### Cloud Services

Azure-managed services supply security, compliance, and elasticity while leaving room for future multi-cloud pivots.
Identity, messaging, analytics, and AI workloads lean on managed offerings to minimize undifferentiated heavy lifting and speed compliance reviews.
Network isolation uses hub-spoke VNets with private endpoints so only vetted paths reach data services.

Summary notes:

- Azure-first services cover identity, networking, and data while keeping optional portability.
- Managed messaging and analytics shorten delivery cycles without sacrificing governance.
- Private endpoints and hub-spoke topology reinforce zero-trust boundaries.

- **Cloud Provider**: Microsoft Azure (Japan East primary, Japan West secondary).
- **API Management**: Azure API Management Premium with multi-region deployment and policy versioning.
- **AI/ML**: Azure OpenAI, Azure Machine Learning, and Cognitive Services for recommendations and linguistics.
- **CDN**: Azure Front Door Standard/Premium with rules engine for language-specific routing.
- **Firewall**: Azure Web Application Firewall + Azure Firewall Manager across hub VNets.
- **Identity Management**: Azure Entra ID with Conditional Access, Identity Protection, and Privileged Identity Management.

## Data Model

The data model reflects domain-driven boundaries, giving each aggregate ownership over its tables while enabling denormalized projections for read-intensive workloads.
Identifiers employ ULIDs to preserve temporal ordering without central coordination and simplify cursor-based pagination.
Sensitive attributes such as names, emails, and addresses are encrypted or hashed with salted digests, with logical deletes feeding anonymization jobs.
Transactional writes remain normalized to enforce invariants, whereas search indexes, caches, and analytics projections denormalize for speed and filtering flexibility.
Outbox tables capture domain events inside the same transaction as state changes, guaranteeing at-least-once publication into Azure Service Bus and consistent replay semantics.

Summary notes:

- Aggregate-per-service design keeps invariants localized and simplifies auditing.
- ULID identifiers enable ordered pagination and shard-friendly data distribution.
- Privacy controls blend encryption, hashing, and anonymization workflows.

- **Key Aggregates**: User, Product, InventoryItem, StockReservation, Cart, Order, Payment, Shipment, PointLedgerEntry, Coupon, NotificationMessage, SupportCase.
- **Event Strategy**: Transactional outbox with schema-validated payloads, replay tooling, and dead-letter dashboards.
- **Projection Strategy**: Read models in Redis/Search, analytics in Synapse/Data Explorer, with lineage tracked via metadata tables.

### Core Entity Relationship Diagram

The diagram summarizes primary relationships between aggregates, highlighting ownership boundaries and event sources that inform downstream services.
It focuses on hotspots impacting checkout, inventory, and loyalty flows so development teams can reason about transaction scope, query patterns, and scaling pressure.
Non-relational projections (search documents, time-series metrics) reference these root entities via IDs, maintaining loose coupling.

Summary notes:

- Orders link customers, payments, shipments, and loyalty accruals through explicit associative tables.
- Inventory reservations protect stock integrity while enabling partial shipment logistics.
- Support and notification domains reference immutable audit trails for compliance checks.

```mermaid
erDiagram
  USER ||--o{ ORDER : places
  USER ||--o{ CART : owns
  USER ||--o{ POINT_TRANSACTION : accrues
  USER ||--o{ SUPPORT_CASE : opens
  ORDER ||--|{ ORDER_ITEM : contains
  ORDER ||--o{ PAYMENT : settles
  ORDER ||--o{ SHIPMENT : fulfilled_by
  ORDER ||--o{ RMA_REQUEST : may_create
  ORDER_ITEM ||--o{ POINT_TRANSACTION : rewards
  PRODUCT ||--o{ ORDER_ITEM : referenced_by
  PRODUCT ||--o{ INVENTORY_ITEM : stocked_as
  INVENTORY_ITEM ||--o{ STOCK_RESERVATION : holds
  COUPON ||--o{ COUPON_REDEMPTION : applies
  ORDER ||--o{ COUPON_REDEMPTION : consumes
  INVENTORY_ITEM ||--o{ NOTIFICATION_MESSAGE : triggers_low_stock
```

## API Design

The API surface favors RESTful conventions for external consumers while internal services selectively use gRPC for latency-sensitive orchestration.
Contracts are authored OpenAPI-first, allowing design reviews and mock testing before implementation lands in any codebase.
Problem+JSON errors, deterministic pagination, and explicit idempotency semantics give clients predictable integration experiences.
Correlation IDs, trace headers, and rate-limit metadata propagate through Azure API Management so observability and throttling remain transparent.
Metrics on usage and error patterns inform versioning, caching, and rate-limit adjustments without disrupting existing clients.

Summary notes:

- OpenAPI-first workflows detect breaking changes before implementation.
- REST plus async events delivers simplicity while preserving resilience.
- Observability metadata remains consistent across gateway, services, and logs.

### API Design Principles

Principles emphasize clarity, reproducibility, and compatibility across customer, partner, and staff integrations.
Uniform verbs, resource naming, and pagination rules reduce friction when teams build SDKs or troubleshoot incidents.
Security controls such as scopes, roles, and conditional headers enforce least privilege while supporting future ABAC extensions.

Summary notes:

- Consistency across endpoints keeps SDK generation simple and predictable.
- Conditional requests and idempotency design protect data integrity during retries.
- Error semantics follow RFC7807 for easier triage and support automation.

- Consistent base path: `/api/v1/` for all public endpoints.
- Resource naming: plural kebab-case (e.g., `/orders`, `/inventory-reservations`).
- HTTP semantics respected; mutating endpoints use POST/PATCH/DELETE with clear preconditions.
- Conditional requests: ETag + `If-Match` for updates, `If-None-Match` for cache validation.
- Pagination strategy: cursor + `limit` (default 20, max 100) with opaque base64 cursor.
- Filtering grammar: `filter[field]=value` and `sort=-createdAt` conventions across collections.
- Idempotency header: `Idempotency-Key` (UUIDv4) cached 30 minutes in Redis with request hash.
- Error shape: RFC7807 with `traceId`, `correlationId`, and support contact link.
- Rate limiting: `X-RateLimit-*` headers published by API Management; adaptive quotas for partners.
- Optional HAL links surface related resources for discoverability where beneficial.

### Common API Response Format

Responses wrap resource payloads in a consistent envelope that conveys metadata, relationships, and paging hints for client SDKs.
The structure supports eventual HAL expansion while remaining lightweight enough for mobile clients and GraphQL federation adapters.
Clients can rely on `meta` for tracing, feature flag exposure, and localized messaging tokens.

Summary notes:

- Data envelopes align with JSON:API-inspired conventions without strict coupling.
- Relationships and links help frontends prefetch adjacent resources efficiently.
- Meta block centralizes observability and pagination markers.

```json
{
  "data": {
    "type": "order",
    "id": "01J9Z6R9S7TQR23Z4F5C6H7KJ8",
    "attributes": {
      "status": "CONFIRMED",
      "totalAmount": {
        "currency": "JPY",
        "value": 45800
      },
      "createdAt": "2025-09-20T02:14:55Z",
      "updatedAt": "2025-09-20T02:15:10Z"
    },
    "relationships": {
      "customer": {
        "data": {
          "type": "user",
          "id": "01J9Z6QX3V4M8N2P6R7S1T5Y9"
        }
      },
      "items": {
        "data": [
          {
            "type": "order-item",
            "id": "01J9Z6RMM3Q2B8X4N6V7P1C0D"
          }
        ]
      }
    },
    "links": {
      "self": "/api/v1/orders/01J9Z6R9S7TQR23Z4F5C6H7KJ8"
    }
  },
  "meta": {
    "correlationId": "3b4f51c7-6f8d-4c1a-9b77-193edb4d88d2",
    "traceId": "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
    "generatedAt": "2025-09-30T04:12:33Z"
  }
}
```

### Common Error Response Format

Error responses adopt RFC7807 with additional fields for traceability, localization, and retry guidance.
Clients receive structured pointers to invalid fields or conflict sources, allowing UI layers to provide actionable feedback.
Support teams can search logs via `traceId` or `correlationId` to reproduce context quickly.

Summary notes:

- RFC7807 baseline ensures interoperability with existing client libraries.
- Additional metadata clarifies whether a retry is safe or escalation is required.
- Security-sensitive details remain redacted while still aiding debugging.

```json
{
  "type": "https://errors.skishop.example.com/order/conflict",
  "title": "Inventory reservation conflict",
  "status": 409,
  "detail": "Requested skis are no longer available for the selected pickup time slot.",
  "instance": "/api/v1/orders/checkout",
  "traceId": "00-4bf92f3577b34da6a3ce929d0e0e4736-13cf0ad21c5d3be1-01",
  "correlationId": "ad41e998-5f38-43b0-9ef5-6abf08f1e0b3",
  "retryable": false,
  "violations": [
    {
      "field": "lineItems[1].sku",
      "message": "SKU 2025-ATOMIC-RACE-175 is fully allocated"
    }
  ],
  "support": {
    "channel": "https://support.skishop.example.com/chat",
    "referenceCode": "ORD-20250920-44321"
  }
}
```

### Endpoint Inventory (Generated)

The following catalog summarizes core REST endpoints, mapping authorization scopes, idempotency guarantees, and primary responsibilities.
It provides a shared source of truth for SDK teams, contract testers, and governance reviewers when evaluating change impact.

Summary notes:

- Coverage spans identity, commerce, fulfillment, and customer care domains.
- Auth scopes align with Entra ID app roles and API Management products.
- Idempotency markers clarify retry safety for client implementers.

| Category | Endpoint | Method(s) | Auth Scope/Role | Idempotent | Description |
| --- | --- | --- | --- | --- | --- |
| Authentication | `/api/v1/auth/sessions` | POST | public (PKCE), staff | No | Exchanges authorization code for session token and refresh grant. |
| Profile | `/api/v1/me` | GET, PATCH | customer, staff, support | GET yes / PATCH no | Retrieves or updates the authenticated user's profile with audit logging and self-service restrictions. |
| Catalog | `/api/v1/catalog/products` | GET | public | Yes | Returns faceted product listings with stock summary hints. |
| Inventory | `/api/v1/inventory/reservations` | POST, DELETE | customer, staff | Yes | Creates or releases stock reservations with TTL metadata. |
| Cart | `/api/v1/carts/{cartId}/checkout` | POST | customer | Yes | Initiates checkout, orchestrating payment auth and point usage. |
| Orders | `/api/v1/orders` | POST, GET | customer, staff | POST yes / GET yes | Creates new orders and lists order history with pagination. |
| Payments | `/api/v1/payments/{paymentId}/captures` | POST | staff, admin | Yes | Captures authorized payments with dual-write to ledger. |
| Points | `/api/v1/points/accruals` | POST | staff, system | Yes | Records loyalty accruals and triggers point balance projection. |
| Coupons | `/api/v1/coupons/validation` | POST | customer, staff | Yes | Evaluates coupon eligibility against cart context. |
| Fulfillment | `/api/v1/fulfillment/shipments` | POST, PATCH | staff | POST yes / PATCH no | Creates shipments and updates status with carrier data. |
| Notifications | `/api/v1/notifications/dispatch` | POST | staff, admin | Yes | Schedules message delivery with channel preferences and retries. |
| Support | `/api/v1/support/cases` | POST, GET | support, admin | POST yes / GET yes | Opens or lists support cases with SLA metadata. |

### Idempotency Policy

Idempotency protects client retries during network issues, orchestrated workflows, and payment gateway callbacks.
Clients submit an `Idempotency-Key` header (UUIDv4) and optional body hash; the platform persists request fingerprints in Redis with 30-minute TTL.
Mutating endpoints return the original response for duplicate keys and reject conflicting payloads with HTTP 409 to surface divergent input.
Keys incorporate tenant/user context to avoid accidental cross-customer collision, and scheduled jobs sweep expired entries into analytics for retry tuning.

Summary notes:

- Idempotency keys live in Redis with structured payload hashes and response snapshots.
- Conflicting replays surface as 409 conflicts with guidance for clients.
- Background jobs analyze reuse patterns to calibrate TTLs and detect abuse.

- **Header**: `Idempotency-Key` (UUIDv4) required on POST/PATCH endpoints mutating state.
- **Storage**: Redis hash `idem:{endpoint}:{key}` storing request hash, response summary, TTL 30 minutes.
- **Conflict Handling**: Same key + different payload → 409 `conflict.idempotency-mismatch` error with original fingerprint.
- **Safe Retries**: Duplicate key returns cached status/body with `Idempotent-Replay: true` header.
- **Cleanup**: Cron job sweeps expired entries hourly and exports metrics to `api.idempotency.replay_rate`.

### Pagination & Filtering

Collection endpoints follow cursor-based pagination to support deep browsing while honoring performance thresholds.
Requests accept `limit` (default 20, max 100) and `cursor` tokens; cursors embed ULID offsets and integrity signatures to prevent tampering.
Filtering uses predictable `filter[field]` syntax with operators such as `eq`, `gte`, and `in`, while sorting defaults to `-createdAt`.
Empty lists return `cursor: null`, and invalid cursor signatures yield HTTP 400 with remediation hints.

Summary notes:

- Cursor pagination avoids large offsets and keeps queries index-friendly.
- Filter grammar mirrors analytical use cases without exposing SQL semantics.
- Terminating pages supply `cursor: null` so clients can complete loops safely.

- **Parameters**: `limit`, `cursor`, `sort`, `filter[field][op]`.
- **Cursor Format**: base64-encoded JSON `{ "offset": "01J9Z...", "signature": "HMAC" }`.
- **Validation**: HMAC-SHA256 signature using rotating key stored in Key Vault; invalid signature → 400.
- **Default Sort**: `-createdAt` (descending); alternate sorts whitelist per endpoint.
- **Metadata**: `meta.pagination` returns `next`, `previous`, `countEstimation`.

### Versioning Strategy

Versioning balances stability with agility by anchoring public APIs on major versions (`/api/v1`) and evolving via additive change.
Breaking changes trigger a new major version with deprecation headers (`Sunset`, `Deprecation`) and minimum six-month overlap.
SDKs include compatibility matrices and feature flags to allow partners to adopt new versions incrementally.
Event contracts follow schema versioning via semantic version numbers embedded in envelopes.

Summary notes:

- Major versions only for breaking REST changes; additive fields require documentation updates.
- Deprecation headers communicate sunset timelines and documentation links.
- Event schemas carry semantic versions to coordinate subscribers.

- **REST Base Path**: `/api/v1` current, `/api/v2` planned for breaking shifts.
- **Deprecation Signals**: `Sunset`, `Deprecation`, and problem link header pointing to migration guide.
- **Support Window**: ≥ 6 months overlap, with 90-day reminders and dashboard tracking adoption.
- **SDK Strategy**: Feature flags toggle v1/v2 behavior; typed clients generated per version.
- **Event Schema**: `schema_version` field increments minor for additive, major for breaking.

### Error Code Catalog (Excerpt)

Error codes map HTTP semantics to actionable categories, enabling dashboards and customer support tooling to triage incidents efficiently.
Each code documents retry safety, escalation paths, and metrics hooks for alerting thresholds.
Below is a representative slice of the catalog spanning checkout, payment, and integration failures.

Summary notes:

- Error codes blend human-readable names with machine-friendly categories.
- Retry guidance helps clients avoid amplifying outages during incidents.
- Codes tie directly into alert thresholds and incident playbooks.

| Code | HTTP | Category | Retryable | Description |
| --- | --- | --- | --- | --- |
| `order.checkout.inventory_conflict` | 409 | business | no | Stock reservation failed because requested quantity exceeded availability. |
| `order.checkout.payment_timeout` | 504 | integration | yes | Payment gateway did not respond within SLA; safe to retry after 5 seconds. |
| `payment.capture.duplicate` | 409 | business | no | Capture request already processed for this authorization; review ledger. |
| `inventory.reservation.expired` | 410 | business | no | Reservation TTL elapsed; client must re-evaluate availability. |
| `notification.dispatch.channel_blocked` | 423 | integration | yes | Downstream email provider temporarily blocked; message queued for retry. |

### Rate Limiting & Throttling

Rate limiting protects shared resources and downstream partners while giving priority lanes to trusted integrations.
Azure API Management enforces product-specific quotas with burst and sustained limits; service-level throttles exist for inventory reservation and payment capture endpoints.
Backpressure metrics feed into Grafana dashboards so operators can distinguish legitimate traffic spikes from abuse.

Summary notes:

- API Management enforces tiered quotas with burst/sustained thresholds.
- Critical endpoints include circuit breakers and adaptive throttles.
- Observability ties rate-limit events to alerts for proactive scaling.

- **Public APIs**: 100 requests/minute/IP burst, 1000/hour sustained; higher quotas via partner agreements.
- **Staff/Admin APIs**: 300 requests/minute with role-based overrides.
- **Inventory Reservation**: Token bucket guarding 50 create ops/second per customer to prevent hoarding.
- **Payment Capture**: Sequential limiter ensures gateway sequencing and ledger integrity.
- **Feedback Loop**: `api.ratelimit.hit` and `api.ratelimit.blocked` metrics exported to Azure Monitor.

### Caching Semantics

Caching rules balance freshness with latency, leveraging Redis, HTTP caching, and client-side strategies.
Catalog, search suggestions, and store hours rely on short-lived CDN or edge caches, while inventory-sensitive data uses conditional GET with rapid invalidation.
Cart and checkout flows avoid shared caches, instead using per-user Redis keys and optimistic concurrency.

Summary notes:

- Catalog data enjoys moderate TTL with explicit invalidation on product or price changes.
- Inventory data relies on ETags and fast Redis invalidations to protect accuracy.
- Cart data remains user-scoped to avoid leakage and concurrency conflicts.

- **Catalog**: CDN TTL 5 minutes; invalidated via `Catalog.Product.Published` event.
- **Inventory Snapshots**: Redis TTL 10 seconds; invalidated on `Inventory.Stock.*` events.
- **Pricing**: Edge cache 2 minutes with currency segmentation; bust on promotion changes.
- **Recommendations**: Cached 5 minutes with fallback to popular list when stale.
- **API Responses**: `Cache-Control: private, max-age=30` for read endpoints; mutating responses `Cache-Control: no-store`.

### Hypermedia / Linking (Optional)

Select endpoints embed hypermedia links to accelerate client navigation without rigidly adopting HAL for every response.
Links focus on workflows like progressing from cart to checkout, referencing RMA status changes, or navigating support escalation steps.
Clients may ignore links, but when honored they reduce round-trips and centralize routing intelligence on the server.

Summary notes:

- Hypermedia links appear where workflows have obvious next actions.
- Links include method hints so clients know expected verbs.
- Adoption is optional; SDKs expose link helpers for convenience.

- **Cart**: `checkout`, `apply-coupon`, `reserve-inventory` links.
- **Order**: `track-shipment`, `start-return`, `download-invoice`.
- **Support Case**: `upload-attachment`, `escalate`, `close`.
- **Admin Inventory**: `adjust-stock`, `view-reservations`, `force-release`.

### OpenAPI Generation

OpenAPI specifications serve as living contracts and feed multiple toolchains, from client SDK generation to documentation sites.
Specs live in the repository and are validated in CI for breaking changes using Spectral and openapi-diff.
API Management imports the OpenAPI documents to drive policy scaffolding and interactive developer portals.

Summary notes:

- OpenAPI documents gate CI; breaking diffs fail pull requests without approvals.
- Specs drive SDK generation, mocks, and API portal content.
- Tooling integrates with API Management for policy deployment.

- **Authoring**: stoplight-studio + VS Code with OpenAPI linting.
- **Validation**: Spectral linters, openapi-diff vs previous release, schemas stored in Git history.
- **SDK Generation**: openapi-generator for TypeScript/Java/Kotlin clients with semantic versioning.
- **Portal Integration**: Azure API Management developer portal auto-sync on merge.
- **Documentation**: ReDoc static site hosted via Azure Static Web Apps for internal review.

### OpenAPI Template Snippet (Example)

The snippet below illustrates the canonical layout and extensions we use for REST endpoints.
It includes Azure API Management-specific extensions for rate limiting and correlation header propagation.

Summary notes:

- Reusable components enforce consistency in error responses and headers.
- Vendor extensions capture policy metadata consumed by API Management.
- Examples document typical request/response payloads for SDK authors.

```yaml
openapi: 3.0.3
info:
  title: Ski Shop E-Commerce API
  version: "1.23.0"
  contact:
    name: Platform Engineering
    email: platform@skishop.example.com
servers:
  - url: https://api.skishop.example.com/api/v1
    description: Production
  - url: https://api-stage.skishop.example.com/api/v1
    description: Staging
paths:
  /orders:
    post:
      summary: Create order
      operationId: createOrder
      tags: [Orders]
      x-az-apim-rate-limit: { calls: 30, renewalPeriod: 60 }
      requestBody:
        required: true
        content:
          application/json:
            schema:
              $ref: '#/components/schemas/CreateOrderRequest'
      responses:
        '201':
          description: Order created
          headers:
            X-Correlation-Id:
              schema:
                type: string
          content:
            application/json:
              schema:
                $ref: '#/components/schemas/OrderResponse'
        '409':
          $ref: '#/components/responses/ConflictError'
components:
  schemas:
    CreateOrderRequest:
      type: object
      required: [cartId, fulfillmentOption]
      properties:
        cartId:
          type: string
          format: ulid
        fulfillmentOption:
          $ref: '#/components/schemas/FulfillmentOption'
    OrderResponse:
      type: object
      properties:
        data:
          $ref: '#/components/schemas/OrderResource'
  responses:
    ConflictError:
      description: Request could not be completed due to domain conflict.
      content:
        application/problem+json:
          schema:
            $ref: '#/components/schemas/Problem'
```

## Authentication & Authorization

Identity and access controls span every layer from Azure Front Door to downstream microservices, with Azure Entra ID issuing RS256 tokens and API Management enforcing policy envelopes before traffic reaches the BFF or domain services.
Scopes and roles map to least-privilege responsibilities, while conditional access and device posture signals drive adaptive MFA and session hardening.
Managed identities, JWKS caching, and outbox-backed revocation events ensure both human and service principals can be governed centrally without leaking secrets or allowing stale credentials to persist in the ecosystem.
For local development, OAuth flows, JWT validation, and CSRF defenses are guarded by the `SAFE_AUTH_ENFORCEMENT` feature flag so engineers can intentionally disable or re-enable them when debugging without impacting higher environments.

Summary notes:

- Entra ID, API Management, and the BFF form a zero-trust perimeter for incoming requests.
- Role and scope granularity balances least-privilege access with future ABAC expansion.
- Revocation events and managed identities prevent lingering credentials or shared secrets.
- Local development routes all auth protections through the `SAFE_AUTH_ENFORCEMENT` flag, keeping parity while allowing controlled toggles.

### Authentication & Authorization Model (Generated)

Authentication relies on Azure Entra ID as the system of record for identities, token issuance, and conditional access enforcement.
Backend services validate RS256 JWTs using JWKS rotation, while the frontend BFF proxies tokens, injects correlation metadata, and enforces per-route scopes.
RBAC app roles map to service-level scopes, with audit logs capturing grant changes and privilege elevation workflows.
Service-to-service calls leverage client credentials with managed identities, avoiding secret sprawl.
Feature flags and policy evaluation contexts prepare the platform for future ABAC extensions.

Summary notes:

- Entra ID centralizes authentication, MFA, and risk-based access policies.
- Tokens propagate through API Management and BFF layers with trace continuity.
- Managed identities replace static secrets for service-to-service communication.

#### Roles & Scopes

Roles align with bounded contexts and least-privilege access, enabling targeted separation of duties across staff groups.
Scopes are intentionally granular, allowing API Management to issue tokens with only the operations a client needs.
Support for future ABAC is enabled via optional claims (e.g., warehouse, brand) without breaking existing RBAC.

Summary notes:

- Customer role limits actions to self-owned resources and read-only catalog endpoints.
- Staff roles split operational duties between store associates and HQ administrators.
- Integration roles power batch jobs and partner connectors with narrow scopes.

| Role | Description | Typical Scopes | Least-Privilege Notes |
| --- | --- | --- | --- |
| customer | Authenticated shopper using storefront or mobile app | `profile.read`, `orders.read`, `orders.write`, `points.read`, `cart.write` | Scoped to `sub`; server enforces `resource.owner == sub` on mutations. |
| staff | In-store associate managing pickups, rentals, and returns | `orders.read`, `orders.fulfill`, `inventory.adjust`, `support.read` | Limited to assigned store via `store_id` claim; inventory adjustments capped. |
| admin | HQ operations managing catalog, pricing, and global settings | `catalog.manage`, `pricing.manage`, `users.manage`, `featureflags.manage` | Requires MFA; actions logged in audit ledger with dual approval for price changes. |
| support | Customer support handling RMAs and escalations | `support.write`, `orders.read`, `notifications.send` | Cannot alter payments; RMA approvals require two-person rule when amount > ¥30,000. |
| integration-system | Trusted backend/partner integration (e.g., ERP, marketing) | `orders.read`, `inventory.read`, `analytics.push` | Issued via client credentials; IP restrictions and throttling applied. |

#### OAuth2 / OIDC Flows

Multiple OAuth2/OIDC flows support diverse client types, from browser-based checkout to automated background jobs.
PKCE is mandated where applicable, and refresh tokens respect sliding expiration with conditional revocation triggers.

Summary notes:

- Authorization code flow with PKCE powers storefront and staff SPAs.
- Client credentials secure backend service calls with managed identities.
- Device code flow prepares for kiosk/tablet experiences with limited keyboards.

| Flow | Use Case | PKCE | Refresh Support | Notes |
| --- | --- | --- | --- | --- |
| authorization_code | Storefront web, backoffice admin console | yes | yes | Tokens include `roles` and `store_id`; enforced by BFF and API Management. |
| client_credentials | Service-to-service (ERP sync, analytics ingestion) | n/a | no | Uses managed identity; access limited via scopes and Azure AD app roles. |
| device_code | Rental counter kiosks, warehouse scanners | n/a | conditional | Refresh enabled for managed devices with compliance policies. |

#### Token Claims (JWT RS256)

JWT payloads include identity, authorization, and traceability fields while omitting sensitive PII.
Hashing is applied to claims that may contain user identifiers, aligning with logging policies.

Summary notes:

- Claims support RBAC decisions and cross-system traceability without exposing PII.
- Hashing strategies keep audit logs safe while enabling correlation.
- Optional claims (store, brand) enable future ABAC expansion.

| Claim | Source | Required | Purpose | Redaction in Logs |
| --- | --- | --- | --- | --- |
| sub | Entra ID | yes | Subject (user/service id) | hash(sub) |
| aud | API Management | yes | Audience validation | literal |
| iss | Entra ID | yes | Issuer validation | literal |
| exp | Entra ID | yes | Expiration | numeric |
| iat | Entra ID | yes | Issued time | numeric |
| roles | App role assignment | conditional | RBAC decisions | hash(list) |
| scope | Entra ID | conditional | Fine-grained access | literal |
| jti | Entra ID | optional | Replay detection/idempotency | hash(jti) |
| correlation_id | API Management | optional | Trace linking | hash(correlation_id) |
| store_id | Conditional access policy | optional | Restrict staff operations to assigned store | hash(store_id) |

#### Authorization Matrix (Sample Generated)

The authorization matrix maps key endpoint categories to roles, clarifying how scopes and conditional rules combine to enforce policies.
Matrix rows align with the endpoint inventory to ease cross-referencing during reviews.

Summary notes:

- Roles have clearly delineated access boundaries.
- Conditional rules leverage custom claims like `store_id` and `channel`.
- Notes column references audit or escalation requirements.

| Endpoint Category | Role | Allowed Methods | Conditional Rules | Notes |
| --- | --- | --- | --- | --- |
| Orders | customer | GET, POST | Restricted to orders where `order.customerId == sub`. | POST requires valid `Idempotency-Key`; triggers loyalty accrual. |
| Orders | staff | GET, PATCH | `store_id` claim must match order fulfillment location. | PATCH (status updates) logged with staff ID and terminal ID. |
| Inventory | staff | GET, PATCH | `inventory.adjust` scope + `store_id` match. | Adjustments >10 units require admin approval token. |
| Catalog | admin | POST, PUT, DELETE | `catalog.manage` scope. | All changes recorded in audit ledger with diff payload. |
| Fulfillment | staff | POST, PATCH | Must possess `orders.fulfill` scope. | Shipment creation triggers `Fulfillment.Shipment.Created` event. |
| Support Cases | support | GET, POST, PATCH | Cases filtered by assigned queue or region. | Sensitive attachments stored encrypted; access logged. |
| Notifications | admin | POST | `notifications.send` scope + dual approval for broadcast messages. | DLQ monitored; admin notified on repeated failures. |
| Analytics | integration-system | POST | IP allow list + `analytics.push` scope. | Payload schema validated; rejects personally identifiable fields. |

### Audit & Integrity

Audit logging ensures forensic readiness and regulatory compliance across financial, support, and access operations.
Every mutating API call writes an immutable log entry capturing actor, resource, before/after hashes, IP, and trace identifiers.
Logs stream to the Logging & Audit service, which enforces retention, tamper checks, and export controls.

Summary notes:

- Immutable audit ledger supports legal and financial investigations.
- Structured entries simplify analytics and anomaly detection.
- Export controls prevent unauthorized sharing of sensitive audit data.

- **Log Shape**: `timestamp`, `actor`, `role`, `action`, `resource_type`, `resource_id`, `before_hash`, `after_hash`, `ip`, `trace_id`.
- **Retention**: 1 year online, 7-year cold archive for financial records.
- **Tamper Detection**: Hash chains with daily notarization in Azure Blob immutable storage.
- **Access**: RBAC-controlled dashboards, alerting on unusual activity patterns.

### MFA Policy (Conditional)

Multi-factor authentication is mandatory for admin and staff roles and conditional for customers exhibiting risk signals.
Entra ID evaluates sign-in risk, device compliance, and location policies to demand MFA challenges when warranted.
Support for FIDO2 keys, authenticator apps, and SMS fallback ensures accessibility across user segments.

Summary notes:

- Admin/staff must use MFA at every interactive login; customers triggered by risk detection.
- FIDO2 preferred; SMS reserved for fallback with rate limits.
- MFA requirements integrate with conditional access policies by geography and device posture.

- **Policies**: Conditional Access enforcing MFA for privileged roles and risky sign-ins.
- **Factors Supported**: Microsoft Authenticator, FIDO2 security keys, SMS (fallback), hardware tokens for call centers.
- **Bypass Handling**: Emergency break-glass accounts rotated quarterly with strict monitoring.
- **Customer Risk**: MFA triggered on unusual device, impossible travel, or high-value actions (e.g., high-ticket purchase).

### Session / Token Revocation

Session management combines token introspection lists, distributed cache for revocation, and short-lived access tokens with refresh flows.
When a refresh token is revoked, corresponding access tokens are blacklisted via Redis and event-driven invalidation messages.
Logout flows trigger `Identity.User.SessionRevoked` events consumed by session-aware services (BFF, notification) to clear caches.

Summary notes:

- Refresh tokens tracked with opaque identifiers tied to device metadata.
- Revocation propagates via Service Bus events to ensure real-time enforcement.
- Short-lived access tokens (10 minutes) limit exposure after compromise.

- **Access Token TTL**: 10 minutes; Refresh Token TTL 14 days sliding with inactivity kill switch.
- **Revocation Store**: Redis + Postgres ledger for auditing revocation reason.
- **Event**: `Identity.User.SessionRevoked` includes device info, ip hash, actor.
- **Admin Forced Logout**: Support tooling can revoke tokens by user, device, or scope.

### Inter-API Communication Patterns

Services communicate via a blend of synchronous REST/gRPC calls and asynchronous events, chosen based on coupling and latency needs.
REST covers user-facing flows requiring immediate confirmation, while Service Bus topics and queues orchestrate longer-running workflows.
Event schemas mirror domain aggregates, enabling downstream processors such as Analytics and Notification to react without tight coupling.

Summary notes:

- Synchronous interfaces serve real-time user experiences; async handles orchestration.
- Topic subscriptions isolate consumers and enable replayable workflows.
- gRPC reserved for internal high-throughput use cases to reduce overhead.

- **Synchronous Communication**:
  - REST API (JSON/HTTP) via API Management for external/internal clients.
  - gRPC (high-performance internal service communication) for low-latency operations.
- **Asynchronous Communication**:
  - Event streaming via Azure Service Bus topics and Event Hubs for analytics.
  - Webhook (external system integration) with HMAC signatures and retry policies.

### Event Payload Example (JSON)

Domain events follow a normalized envelope with metadata fields supporting idempotency, tracing, and version governance.
Payloads contain aggregate-specific details and omit sensitive fields, instead referencing hashed identifiers where necessary.

Summary notes:

- Envelope fields remain consistent across contexts for observability and replay.
- Payload includes business-critical deltas and avoids embedding secrets.
- HMAC signatures on external deliveries preserve integrity and non-repudiation.

```json
{
  "id": "01J9Z9PVNY6M9TBD4C7QG6V1HK",
  "type": "Order.Order.Created",
  "occurred_at": "2025-09-20T02:14:55Z",
  "producer": "sales-management-service",
  "schema_version": "1.4.0",
  "correlation_id": "3b4f51c7-6f8d-4c1a-9b77-193edb4d88d2",
  "trace_id": "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
  "payload": {
    "orderId": "01J9Z6R9S7TQR23Z4F5C6H7KJ8",
    "customerId": "01J9Z6QX3V4M8N2P6R7S1T5Y9",
    "status": "CONFIRMED",
    "totalAmount": {
      "currency": "JPY",
      "value": 45800
    },
    "lineItems": [
      {
        "sku": "2025-ATOMIC-RACE-175",
        "quantity": 1,
        "fulfillmentType": "SHIPMENT"
      }
    ],
    "reservations": [
      {
        "reservationId": "01J9Z6S1G5M7N9P2Q4V6T8Y0Z",
        "expiresAt": "2025-09-20T02:44:55Z"
      }
    ]
  },
  "signature": {
    "algorithm": "HMAC-SHA256",
    "key_id": "event-key-2025-q1",
    "value": "tJ7Y0s5KfXg2QyT9Km8wVz4L6n3Bv1PdE0aHc+uS2Zk="
  }
}
```

## Appendix A. Pagination & Listing Guidance

Cursor-based pagination is mandatory for all externally exposed list endpoints to guarantee deterministic traversal, even as seasonal campaigns add new items mid-browse.
Cursors encode ULID plus sort metadata using base64 and are opaque to callers; the API rejects tampered values with 400 errors to prevent data leakage.
Default page size is 20 with a hard ceiling of 100; administrative exports may opt into page/size pairs but must flag `X-Export-Mode` for audit logging.
Sort fields use kebab-case names and support ascending or `-` prefixed descending order, while filters follow `filter[field]=value` grammar with server-side validation to block unsupported combinations.
Terminal pages return `next: null` and an empty `data` array, ensuring clients know when iteration ends without confusing 204 responses or status codes.

Summary notes:

- Cursor includes ULID + sort direction; tampering triggers 400 with `pagination.cursor.invalid`.
- Default `limit=20`, maximum 100; admin exports require `X-Export-Mode: true` header.
- `meta.pagination` returns `next`, `previous`, `countEstimate` for consistent UX.

Sample request:

```http
GET /api/v1/products?filter[category]=skis&limit=20&cursor=eyJjdXJzb3IiOiIwMUk5WiJ9 HTTP/1.1
Authorization: Bearer <token>
X-Correlation-Id: 4d9cbe31-7e4d-4d9b-8fba-5d3b1c31a8e2
```

Sample response:

```json
{
  "data": [
    { "id": "01J9Z6R9S7TQR23Z4F5C6H7KJ8", "name": "Atomic Redster X9" }
  ],
  "meta": {
    "pagination": {
      "next": "eyJjdXJzb3IiOiIwMUk5WiIsICJkaXIiOiJm" ,
      "previous": "eyJjdXJzb3IiOiIwMUk5USJ9",
      "countEstimate": 284
    }
  }
}
```

## Appendix B. Outbox Retention & DLQ Handling

Outbox tables retain events for seven days to support replay, audit investigations, and late-subscribing analytics jobs without bloating storage.
A nightly purge job executes at 02:00 JST, archiving redacted payload hashes to Azure Blob immutable storage before deleting rows to preserve auditability while controlling cost.
Dead-letter queues (DLQs) trigger alerts when message count exceeds 50 or oldest message age surpasses 30 minutes, prompting on-call review and, if needed, coordinated replay.
Replay tooling rehydrates failed events into a quarantine topic, verifying signature hashes and idempotency fingerprints prior to republishing to production topics.
Operators must document residual risk and remediation in the incident tracker, including follow-up tasks such as consumer bug fixes or schema extensions, before closing the loop.

Summary notes:

- Retention: 7 days in primary outbox; purge archive kept 90 days in immutable Blob storage.
- DLQ alert thresholds: >50 messages or oldest >30 minutes with PagerDuty SEV2 page.
- Replay pipeline validates HMAC signature and Idempotency-Key hash before publish.

| Item | Value | Notes |
| --- | --- | --- |
| Purge Schedule | Daily 02:00 JST | Terraform-managed Logic App with retry + alerting |
| Archive Storage | `outbox-archive` Blob container (immutability 90 days) | Stores payload hash + metadata only |
| Replay Command | `make replay-outbox service=<svc>` | Runs in isolated namespace with feature flag guard |
| DLQ Dashboard | Grafana panel `event.dlq.depth` | Links to runbook and auto-creates incident note |

## Appendix C. Testing Strategy

Testing spans fast unit coverage through chaos experiments to ensure peak-season reliability.
Unit and slice tests guard domain invariants, component tests validate REST controllers, and contract suites enforce consumer expectations for both REST and events before deployment.
Integration harnesses leverage Testcontainers with Service Bus and PostgreSQL to confirm outbox publishing, while nightly k6 scenarios exercise checkout, reservation, and notification flows.
Security testing integrates OWASP ZAP DAST scans weekly, and dependency vulnerability scanning gates every pull request.
Chaos drills inject Service Bus latency and Redis outages quarterly to validate bulkhead isolation and fallback messaging.

Summary notes:

- Contract tests (REST + event) block schema drift and ensure backward compatibility.
- Load and chaos suites rehearse checkout and reservation resilience before peak dates.
- Security posture monitored via static analysis (SonarQube) and scheduled ZAP scans.

| Risk | Test Coverage | Evidence |
| --- | --- | --- |
| Duplicate order submission | Idempotency unit tests + contract replay of POST /orders | GitHub Actions `orders-idempotency.yml` artifact |
| Inventory oversell | Integration scenario with Testcontainers + concurrent reservations | Load test report `perf/inventory-2025-09.md` |
| Payment gateway timeout | k6 chaos scenario injecting 3s latency + retry assertion | Grafana dashboard `checkout.chaos` screenshots |
| Schema drift | Pact & openapi-diff gate per service | CI job `contract-verify` summary |
| Security regression | OWASP ZAP weekly scan + dependency-check | Security board ticket links (SLA 72h) |

## Appendix D. Feature Flags Summary

Feature flags enable progressive delivery and fast rollback without redeploying during high-traffic periods.
Flags are registered in Azure App Configuration with LaunchDarkly mirrors for experimentation, and each flag includes owner, metrics, rollback criteria, and sunset schedule.
Operational (OPS) flags control circuit breakers and throttles, feature (FEAT) flags gate new capabilities, and safety (SAFE) flags allow instant kill-switch for risky integrations.
Change approvals require Jira references and observability dashboards tracking both technical and business KPIs before expanding rollout percentages.

Summary notes:

- Flags categorized as FEAT/OPS/SAFE with explicit owners and success metrics.
- Rollouts staged (1% → 10% → 25% → 50% → 100%) with automated health checks.
- Sunset dates enforced; stale flags trigger Renovate reminder PRs.

| Flag | Purpose | Type | Default | Metrics | Rollback Trigger | Owner | Sunset Date |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `FEAT_CART_DYNAMIC_PACKAGES` | Enable dynamic rental bundle builder | FEAT | Off | Cart conversion %, error rate | Error rate >1% or latency p95 >1.5s | Product Engineering Lead | 2026-01-15 |
| `OPS_PAYMENT_GATEWAY_FAILOVER` | Route payments through secondary PSP | OPS | Off | Authorization success %, gateway health | Primary PSP restored stability | Payments SRE | 2025-12-01 |
| `SAFE_RECO_AI_ROLLOUT` | Kill switch for recommendation service | SAFE | On | Recommendation latency, DLQ depth | Event failure rate >2% or accuracy complaints | Data Platform Owner | 2025-03-01 |

## Appendix E. Configuration Properties

Configuration follows a hierarchical model: secure secrets live in Key Vault, dynamic flags in App Configuration, and static defaults in environment variables with documentation below.
Every property lists allowable ranges, change strategy, and whether hot reload is permitted; operations teams rely on this appendix during incident mitigation to adjust throttles or enable fallbacks safely.
Sensitive values are masked in logs and require break-glass approval to change in production, while non-sensitive toggles can be adjusted within guardrail thresholds via self-service tooling.

Summary notes:

- Secrets retrieved via managed identity; application never stores raw values on disk.
- Hot reload supported only for explicitly marked properties; others require redeploy.
- Change playbooks reference Jira tickets and include rollback instructions per property.

| Property | Default | Range / Enum | Purpose | Change Strategy | Sensitive | Source |
| --- | --- | --- | --- | --- | --- | --- |
| `CHECKOUT_MAX_PARALLEL_RESERVATIONS` | 3 | 1–5 | Prevents reservation hoarding per customer session | Hot reload via AppConfig with audit log | No | Azure App Configuration |
| `PAYMENT_GATEWAY_TIMEOUT_MS` | 3000 | 2000–5000 | Upstream PSP request timeout | Redeploy with versioned config map | No | Env var (per environment) |
| `EVENT_SIGNATURE_KEY_ID` | `event-key-2025-q1` | Rotating ULID | Active HMAC signing key identifier | Key rotation runbook; dual-publish window | Yes | Azure Key Vault |
| `FEATURE_FLAG_SDK_KEY` | masked | String | LaunchDarkly SDK credential | Break-glass change, requires incident manager approval | Yes | Azure Key Vault |
| `SEARCH_RELEVANCE_PROFILE` | `winter-boost-v2` | Named profiles | Selects Cognitive Search scoring profile | Hot swap allowed with rollback script | No | Azure App Configuration |

## Appendix F. Security & Data Classification

Data classification aligns with enterprise taxonomy, tagging each field as Public, Internal, PII, or Sensitive Order Data and mapping to encryption policies.
Access to PII and payment artifacts requires least-privilege RBAC, dual approval for exports, and logging under the immutable audit ledger discussed earlier.
Threat modeling identifies top attack vectors and couples them to mitigations, residual risk, and recombination review dates to ensure ongoing vigilance.
Security posture reviews occur quarterly, incorporating findings from penetration tests, bug bounty submissions, and automated scanners.

Summary notes:

- PII encrypted at rest (PostgreSQL TDE + column-level AES) and hashed in logs.
- Payments and loyalty ledgers require dual authorization for any exports.
- Residual risks documented with re-evaluation cadence (≤90 days).

| Data Domain | Classification | Controls |
| --- | --- | --- |
| Customer profile (name, email, phone) | PII | Column-level encryption, masked logs, access via scoped roles |
| Payment token + ledger entries | SENSITIVE_ORDER | PCI segment, vault tokenization, dual-control exports |
| Inventory metrics, catalog data | INTERNAL | Role-based access, caching with read-only replicas |
| Marketing content, blogs | PUBLIC | CDN cache, minimal controls |

| Threat | Vector | Mitigation | Residual Risk | Review Date |
| --- | --- | --- | --- | --- |
| Token replay | Stolen refresh token | Redis blacklist + short access token TTL + device binding | Low (requires token theft + quick use) | 2025-12-01 |
| SQL injection | Malicious input via admin tools | Parameterized queries, WAF rules, input validation | Very low | 2025-09-01 |
| Service Bus spoofing | Forged event payloads | HMAC signature validation + key rotation + schema registry | Low | 2025-11-15 |
| Insider data exfiltration | Privileged misuse | Privileged Identity Management, audit ledger, anomaly detection | Medium (needs ongoing monitoring) | 2025-10-01 |

## Appendix G. Resilience Overrides & Capacity Baselines

Resilience tuning ensures services degrade gracefully under stress while meeting target SLOs during the November–February surge.
Timeouts scale with downstream p95 latency and include jittered retries; circuit breakers guard third-party integrations to avoid cascading outages.
Fallback behaviors range from cached responses to static content or queue buffering, and every override has documented rollback steps once the incident subsides.
Capacity baselines inform autoscaler thresholds and guide pre-peak rehearsals, with metrics feeding dashboards for trend analysis.

Summary notes:

- Timeouts set to p95 × 1.5 with capped retries; jitter prevents thundering herd.
- Circuit breakers open after 10% failure rate over 60s, half-open probes limited to 3.
- Peak throughput rehearsed quarterly; baselines stored alongside load-test artifacts.

| Service / Operation | Timeout | Retries (Backoff) | Circuit Breaker | Fallback |
| --- | --- | --- | --- | --- |
| Checkout → Payment PSP | 3s | 2 retries (100ms, 300ms jittered) | Open on 10% failures, 30s cool-down | Route to secondary PSP via OPS flag |
| Inventory reservation | 500ms | 1 retry (50ms jitter) | Bulkhead thread pool (size 8) | Serve cached availability with warning |
| Recommendation fetch | 800ms | 0 retries | Fallback after >5 failures/min | Return popular products list |
| Notification send | 2s | 3 retries (100ms exponential) | Queue length trigger for circuit | Store message for later replay |

- **Fallback Behaviors**: Cached price snapshot, static recommendations, deferred notifications processed via background jobs.
- **Capacity Baselines**: Checkout sustained 900 rps (p95 820ms), inventory reservation 1500 ops/s, notification pipeline 25k msgs/min.
- **Evidence Links**: Load test reports in `perf/2025q3/` and Grafana dashboard `resilience.baselines`.

## Appendix H. DLQ / Outbox Triage Runbook

When DLQ depth exceeds thresholds or monitoring flags repeated retries, operators follow this runbook to triage, replay, and document outcomes.
Detection relies on Azure Monitor alerts (`event.dlq.depth`, `event.dlq.oldestAge`) that post into Teams and open PagerDuty incidents.
The triage checklist validates environment, consumer health, schema versions, and recent deployments before deciding between replay, quarantine, or rollback.
Replay executes via scripted jobs that drain DLQ messages into a staging topic, applying idempotency checks and regression tests prior to reintroduction.
Closeout requires updating incident records, notifying stakeholders, and scheduling postmortem tasks if root cause stems from code changes or third-party outages.

Summary notes:

- Alerting integrates Azure Monitor, PagerDuty, and Teams for rapid awareness.
- Decision tree differentiates consumer bug vs. transient outage to avoid unsafe replays.
- Replay tooling guarantees idempotency and signatures before requeueing.

| Step | Action | Owner |
| --- | --- | --- |
| 1 | Confirm alert context (service, namespace, timestamp) | On-call engineer |
| 2 | Inspect consumer logs + dashboards for errors | Service owner |
| 3 | If consumer healthy, snapshot DLQ payload metadata | On-call engineer |
| 4 | Execute `make dlq-drain service=<svc>` (staging topic) | Incident commander |
| 5 | Validate replay success, monitor metrics 30 minutes | Service owner |
| 6 | Update incident ticket with cause, remediation, follow-up tasks | Incident commander |

- **Decision Tree**: Transient infra issue → replay immediately; schema mismatch → roll back deployment, fix contract, replay post-patch; poisoned message → quarantine and open defect.
- **Communication**: Notify #ops-alerts, affected product leads, and record summary in weekly ops report.
- **Postmortem**: Required for repeat incidents or customer-impacting delays (>1h). Include preventive actions with owners and due dates.
