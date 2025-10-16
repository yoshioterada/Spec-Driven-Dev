# Ski Shop E-commerce Platform Design Specification (Fully English Translation)

<!-- NOTE: This file is a fully English translated variant of `spec-template-en.md`. Original placeholder structures and Handlebars-style tags are preserved. Section headings that were in Japanese have been translated, but if tooling relies on original Japanese headings keep the original file as the canonical source. -->

<!-- META_GENERATION_INSTRUCTIONS
Unmodified from original (see source file for detailed generation engine rules).
END_META_GENERATION_INSTRUCTIONS -->

## Technology Stack (Legacy Placeholder - Use Canonical Below) <!-- SECTION:DUP_TECH_STACK_SECOND -->

<!-- NARRATIVE_PLACEHOLDER:TECH_STACK {{GENERATE narrative 500-800 chars summarizing overall technology selection rationale, alignment with NFRs, trade-offs, future extensibility. Reference REQ.deployment_preferences, REQ.data_storage_requirements, REQ.project_constraints.compliance}} -->

### Backend (Generated)

| Aspect | Selection | Source / Derivation |
|--------|-----------|---------------------|
<!-- markdownlint-disable MD055 MD056 -->
{{#each BACKEND_TECH_CHOICES}}
| {{this.aspect}} | {{this.selection}} | {{this.source}} |
{{/each}}
<!-- markdownlint-enable MD055 MD056 -->

<!-- {{#if REQ.primary_functions}} Additional derived capabilities can be appended here {{/if}} -->

### Frontend (Generated)
<!-- EXAMPLE_ONLY_START -->
<!-- Example explanatory block retained. -->
<!-- EXAMPLE_ONLY_END -->

**Name**: {{MICROSERVICE_NAME_PLACEHOLDER}}

**Source JSON Key**: `{{MICROSERVICE_JSON_KEY}}`

**Raw Description (from JSON)**:

```text
{{MICROSERVICE_RAW_DESCRIPTION}}
```

**Parsed Responsibilities (split sentences / clauses)**:
{{#each MICROSERVICE_RESPONSIBILITIES}}

- {{this}}

{{/each}}

**Core Entities (Derived Heuristic)**:
{{#each MICROSERVICE_ENTITIES}}

- {{this}}

{{/each}}

**Data Stores (Inferred)**:
{{#each MICROSERVICE_DATA_STORES}}

- {{this}}

{{/each}}

**Integration Events (Proposed)**:
{{#each MICROSERVICE_EVENTS}}

- {{this}}

{{/each}}

**Non-Functional Emphasis (Extracted Keywords)**:
{{#each MICROSERVICE_NFR_TAGS}}

- {{this}}

{{/each}}

**Component Architecture Diagram (Template)**:

```mermaid
graph TB
  subgraph "{{MICROSERVICE_NAME_PLACEHOLDER}}"
    /* Lines 93-102 omitted */
  AUTH --> IDP[{{REQ.deployment_preferences.api_gateway}} / Identity]
```

**Sequence Diagram (Request Flow Template)**:
<!-- EXAMPLE_ONLY_START -->
<!-- Generator guidance retained. -->
<!-- EXAMPLE_ONLY_END -->

```mermaid
%% TEMPLATE: Generic Microservice Request Flow
sequenceDiagram
  %% Participants
  /* Lines 121-154 omitted */
  {{/each}}
```

<!-- EXAMPLE_ONLY_START -->
### 6. (Example Removed Placeholder)
<!-- EXAMPLE_ONLY_END -->

### 7. Authentication Service (OAuth) <!-- EXAMPLE_ONLY_START -->

**Responsibilities**:

{{#each AUTH_RESPONSIBILITIES}}

- {{this}}

{{/each}}

**Technology Stack**:
{{#each AUTH_TECH_STACK}}

- {{this}}

{{/each}}

**Security Features**:
{{#each AUTH_SECURITY_FEATURES}}

- {{this}}

{{/each}}

**Component Architecture Diagram**:

```mermaid
%% TEMPLATE: Authentication Service Component Architecture
graph TB
  subgraph "{{AUTH_COMP_SUBGRAPH_NAME}}"
    /* Lines 199-213 omitted */
  {{/each}}
```

```mermaid
%% TEMPLATE: OAuth Authentication Flow (Generic)
sequenceDiagram
  %% Participants
  /* Lines 225-254 omitted */
  {{/each}}
```

### 8. Product Sales Website (Frontend) <!-- EXAMPLE_ONLY_START -->

**Responsibilities (Template)**:
{{#each FE_RESPONSIBILITIES}}

- {{this}}

{{/each}}

**Technology Stack**:
<!-- markdownlint-disable MD032 -->
{{#each FE_TECH_STACK}}

- {{this}}

{{/each}}
<!-- markdownlint-enable MD032 -->

**Accessibility**:
<!-- markdownlint-disable MD032 -->
{{#each FE_ACCESSIBILITY}}

- {{this}}

{{/each}}
<!-- markdownlint-enable MD032 -->

**Component Architecture Diagram**:

```mermaid
%% TEMPLATE: Frontend Component Architecture
graph TB
  subgraph "{{FE_COMP_SUBGRAPH_NAME}}"
    /* Lines 305-319 omitted */
  {{/each}}
```

**Sequence Diagram (Product Browsing and Purchase Flow Template)**:

```mermaid
%% TEMPLATE: Frontend Browsing & Purchase Flow
sequenceDiagram
  %% Participants
  /* Lines 335-374 omitted */
  end
```

### 9. Coupon Service <!-- EXAMPLE_ONLY_START -->

**Responsibilities (Template)**:
{{#each COUPON_RESPONSIBILITIES}}

- {{this}}

{{/each}}

**Main Entities (Template)**:
{{#each COUPON_MAIN_ENTITIES}}

- {{this}}

{{/each}}

**Data Store (Template)**:
{{#each COUPON_DATA_STORES}}

- {{this}}

{{/each}}

**Component Architecture Diagram**:

```mermaid
%% TEMPLATE: Coupon Service Component Architecture
graph TB
  subgraph "{{COUPON_COMP_SUBGRAPH_NAME}}"
    /* Lines 421-435 omitted */
  {{/each}}
```

**Sequence Diagram (Coupon Application Process Template)**:

```mermaid
%% TEMPLATE: Coupon Application Process
sequenceDiagram
  %% Participants
  /* Lines 453-507 omitted */
  {{/each}}
```

### 10. Point Management Service <!-- EXAMPLE_ONLY_START -->

**Responsibilities (Template)**:
{{#each POINT_RESPONSIBILITIES}}

- {{this}}

{{/each}}

**Main Entities (Template)**:
{{#each POINT_MAIN_ENTITIES}}

- {{this}}

{{/each}}

**Data Store (Template)**:
<!-- markdownlint-disable MD032 -->
{{#each POINT_DATA_STORES}}

- {{this}}

{{/each}}
<!-- markdownlint-enable MD032 -->

**Component Architecture Diagram**:

```mermaid
%% TEMPLATE: Point Management Service Component Architecture
graph TB
  subgraph "{{POINT_COMP_SUBGRAPH_NAME}}"
    /* Lines 556-570 omitted */
  {{/each}}
```

**Sequence Diagram (Point Grant Process Template)**:

```mermaid
%% TEMPLATE: Point Grant & Expiry Flow
sequenceDiagram
  %% Participants

  {{/each}}
```

## Technology Stack <!-- PRIMARY_CANONICAL_TECH_STACK -->

<!-- NARRATIVE_PLACEHOLDER:TECH_STACK {{GENERATE narrative 500-800 chars explaining selection of backend, frontend, messaging, storage, and observability tooling referencing non-functional requirements and Azure alignment.}} -->

### Backend (Canonical Generated Section)

- **Primary Language**: {{BACKEND_LANGUAGE}} (derive from dominant stack; fallback to "Java 21")
- **Primary Framework**: {{BACKEND_FRAMEWORK}}
- **Build Tool**: {{BACKEND_BUILD_TOOL}}
- **API Documentation**: {{BACKEND_API_DOC_TOOL}}
- **Testing Stack**:
  {{#each BACKEND_TESTING}}
    {{this}}
  {{/each}}
- **Data Access Libraries**:
  {{#each BACKEND_DATA_ACCESS}}
    {{this}}
  {{/each}}
- **Messaging Layer**: {{REQ.deployment_preferences.messaging}}
- **Resilience / Integration Libraries**:
  {{#each BACKEND_RESILIENCE_LIBS}}
    {{this}}
  {{/each}}
- **Observability / Monitoring**:
  {{#each BACKEND_MONITORING}}
    {{this}}
  {{/each}}

### Frontend (Canonical Generated Section)

**Web Application Stack**:

- **Framework**: {{FRONTEND_FRAMEWORK}}
- **Language**: {{FRONTEND_LANGUAGE}}
- **State Management**:
  {{#each FRONTEND_STATE_MGMT}}
  {{this}}
  {{/each}}
- **UI / Styling**:
  {{#each FRONTEND_UI_LIBS}}
  {{this}}
  {{/each}}
- **API Integration Clients**:
  {{#each FRONTEND_API_CLIENTS}}
  {{this}}
  {{/each}}
- **Testing Tools**:
  {{#each FRONTEND_TESTING}}
  {{this}}
  {{/each}}
- **Internationalization**: {{FRONTEND_I18N_LIB}} (Targets: {{REQ.project_constraints.languages_initial}}; Future: {{REQ.non_functional_requirements.i18n}})

- **Admin Interface**:

  {{#each FRONTEND_ADMIN_UI_LIBS}}
    {{this}}
  {{/each}}

### Data Store

- **Relational DB**: PostgreSQL 16
- **NoSQL DB**: MongoDB 7
- **Cache**: Redis 7.2
- **Search Engine**: Elasticsearch 8.12
- **Storage**: Azure Blob Storage
- **Message Broker**: Apache Kafka 3.6

### Infrastructure

<!-- NARRATIVE_PLACEHOLDER:INFRA_SECTION {{GENERATE narrative 500-800 chars articulating environment tiers (dev/test/stage/prod), automation, resilience (multi-AZ), cost efficiency, and alignment with scaling rehearsal strategy. Reference REQ.deployment_preferences + REQ.non_functional_requirements.availability + project_constraints.scaling_strategy}} -->

#### Environment Matrix (Generated)

| Environment | Compute | Data Stores | Messaging | Observability | Notes |
|-------------|---------|------------|-----------|--------------|-------|
| Dev | {{DEV_COMPUTE_STACK}} | {{DEV_DATA_STORES}} | {{DEV_MESSAGING_STACK}} | {{DEV_OBSERVABILITY_STACK}} | ephemeral / seeded data |
| Test | {{TEST_COMPUTE_STACK}} | {{TEST_DATA_STORES}} | {{TEST_MESSAGING_STACK}} | {{TEST_OBSERVABILITY_STACK}} | integration + contract tests |
| Stage | {{STAGE_COMPUTE_STACK}} | {{STAGE_DATA_STORES}} | {{STAGE_MESSAGING_STACK}} | {{STAGE_OBSERVABILITY_STACK}} | prod parity, load rehearsal |
| Prod | {{PROD_COMPUTE_STACK}} | {{PROD_DATA_STORES}} | {{PROD_MESSAGING_STACK}} | {{PROD_OBSERVABILITY_STACK}} | SLO enforcement |

#### CI/CD Pipeline Components

- Orchestrator: {{CI_PIPELINE_TOOL_PLACEHOLDER}}
- IaC: {{IAC_TOOLING}}
- Security Scan: {{SECURITY_SCANNER_STACK}}
- Quality Gates: {{QUALITY_GATES_STACK}}
- Image Hardening: {{CONTAINER_BASE_IMAGE_POLICY}}

#### Infrastructure Diagram (Generated)

```mermaid
flowchart TB
  user[End User] --> fd[{{REQ.deployment_preferences.cdn}}]
  /* Lines 740-753 omitted */
  class pg,redis,search,blob,synapse data;
```

#### Automation & Governance

- Drift Detection: {{DRIFT_DETECTION_STRATEGY}}
- Policy as Code: {{POLICY_AS_CODE_STACK}}
- Secrets Distribution: {{SECRET_DISTRIBUTION_MODEL}}
- Key Rotation Interval: {{KEY_ROTATION_INTERVAL}}
- Cost Budget Alerts: {{COST_ALERTING_STRATEGY}}

#### Scaling & Capacity

- Autoscaling Signals: {{AUTOSCALING_SIGNALS}}
- Peak Rehearsal Window: {{PEAK_REHEARSAL_SCHEDULE}}
- Capacity Buffer (%): {{CAPACITY_BUFFER_PERCENT}}
- Cold Start Mitigation: {{COLD_START_STRATEGY}}

#### Operational Tooling

- Runbook Repository: {{RUNBOOK_LOCATION}}
- Incident ChatOps: {{CHATOPS_TOOL}}
- Feature Flag System: {{REQ.deployment_preferences.feature_flags}}
- Release Strategy: {{RELEASE_STRATEGY}}

---

### Cloud Services

- **Cloud Provider**: {{REQ.deployment_preferences.cloud_provider}}
- **API Management**: {{REQ.deployment_preferences.api_gateway}}
- **AI/ML**: {{AI_ML_SERVICES_PLACEHOLDER}}
- **CDN**: {{REQ.deployment_preferences.cdn}}
- **Firewall**: {{FIREWALL_SERVICE_PLACEHOLDER}}
- **Identity Management**: {{IDENTITY_PLATFORM_PLACEHOLDER}}

## Data Model

<!-- NARRATIVE_PLACEHOLDER:DATA_MODEL_JP {{GENERATE narrative 500-800 chars (English) summarizing aggregate boundaries, normalization vs denormalization strategy, event-driven projections, and sensitive data handling approach.}} -->

### Core Entity Relationship Diagram

```mermaid
erDiagram
  %% TEMPLATE: Core Entity Relationship Diagram
  /* Lines 798-816 omitted */
  {{/each}}
```

## API Design

<!-- NARRATIVE_PLACEHOLDER:API_OVERVIEW {{GENERATE narrative 500-800 chars summarizing API style, consistency guarantees, versioning, error contract, idempotency, performance, and evolution strategy. Reference governance + REQ.non_functional_requirements + security requirements.}} -->

### API Design Principles

- Consistent base path: `/api/v{{API_VERSION_MAJOR}}/`
- Resource naming: plural hyphen-separated
- HTTP semantics respected
- Conditional requests: ETag + `If-Match`
- Pagination strategy: {{API_PAGINATION_STRATEGY}} (default {{API_DEFAULT_PAGE_SIZE}} max {{API_MAX_PAGE_SIZE}})
- Filtering grammar and sorting conventions
- Idempotency header `{{IDEMPOTENCY_HEADER}}` (TTL {{IDEMPOTENCY_TTL_MINUTES}}m)
- Error shape: RFC7807
- Rate limiting: {{API_RATE_LIMIT_RULE}}
- Optional HAL

### Common API Response Format

```json
{
  "data": {{RESPONSE_DATA_EXAMPLE}}
}
```

### Common Error Response Format

```json
{
  "type": "https://{{ERROR_NAMESPACE}}/{{ERROR_CODE}}"
}
```

### Endpoint Inventory (Generated)

| Category | Endpoint | Method(s) | Auth Scope/Role | Idempotent | Description |
|----------|----------|-----------|-----------------|-----------|-------------|
<!-- {{#each API_ENDPOINTS}} -->
| {{this.category}} | `{{this.path}}` | {{this.methods}} | {{this.auth}} | {{this.idempotent}} | {{this.description}} |
<!-- {{/each}} -->

### Idempotency Policy

(Policy description unchanged.)

### Pagination & Filtering

(Description unchanged.)

### Versioning Strategy

(Description unchanged.)

### Error Code Catalog (Excerpt)

| Code | HTTP | Category | Retryable | Description |
|------|------|----------|-----------|-------------|
<!-- {{#each API_ERROR_CODES}} -->
| {{this.code}} | {{this.http}} | {{this.category}} | {{this.retryable}} | {{this.description}} |
<!-- {{/each}} -->

### Rate Limiting & Throttling

(Description unchanged.)

### Caching Semantics

(Description unchanged.)

### Hypermedia / Linking (Optional)

(Description unchanged.)

### OpenAPI Generation

(Description unchanged.)

### OpenAPI Template Snippet (Example)

```yaml
openapi: 3.0.3
info:
  title: {{REQ.system_name}} Consolidated API
```

### Authentication & Authorization Model (Generated)

<!-- NARRATIVE_PLACEHOLDER:AUTH_MODEL {{GENERATE narrative 500-800 chars describing identity provider usage, token validation pipeline, RBAC role strategy, etc.}} -->

#### Roles & Scopes

| Role | Description | Typical Scopes | Least-Privilege Notes |
|------|-------------|----------------|-----------------------|
<!-- {{#each deriveRoles REQ.security_requirements REQ.microservices}} -->
| {{this.role}} | {{this.description}} | {{this.scopes}} | {{this.notes}} |
<!-- {{/each}} -->

#### OAuth2 / OIDC Flows

| Flow | Use Case | PKCE | Refresh Support | Notes |
|------|----------|------|-----------------|-------|
| authorization_code | Interactive web & SPA | yes | yes | {{AUTH_FLOW_AUTHZ_CODE_NOTES}} |
| client_credentials | Service-to-service (internal) | n/a | no | {{AUTH_FLOW_CLIENT_CRED_NOTES}} |
| device_code | Kiosk / limited-input (future) | n/a | depends | {{AUTH_FLOW_DEVICE_NOTES}} |

#### Token Claims (JWT RS256)

| Claim | Source | Required | Purpose | Redaction in Logs |
|-------|--------|----------|---------|-------------------|
| sub | IdP | yes | Subject (user/service id) | hash(sub) |
| aud | Config | yes | Audience validation | literal |
| iss | IdP | yes | Issuer validation | literal |
| exp | IdP | yes | Expiration | numeric |
| iat | IdP | yes | Issued time | numeric |
| roles | Mapping | conditional | RBAC decisions | hash(list) |
| scope | IdP | conditional | Fine-grained access | literal |
| jti | IdP | optional | Replay detection/idempotency | hash(jti) |
| correlation_id | Gateway | optional | Trace linking | hash(correlation_id) |

#### Authorization Matrix (Sample Generated)

| Endpoint Category | Role | Allowed Methods | Conditional Rules | Notes |
|-------------------|------|-----------------|-------------------|-------|
<!-- {{#each buildAuthMatrix API_ENDPOINTS}} -->
| {{this.category}} | {{this.role}} | {{this.methods}} | {{this.condition}} | {{this.notes}} |
<!-- {{/each}} -->

### Audit & Integrity

(Description unchanged.)

### MFA Policy (Conditional)

(Conditional block retained.)

### Session / Token Revocation

(Description unchanged.)

### Inter-API Communication Patterns

- **Synchronous Communication**:
  - REST API (JSON/HTTP)
  - gRPC (high-performance internal service communication)
- **Asynchronous Communication**:
  - Event streaming (Apache Kafka)
  - Webhook (external system integration)

### Event Payload Example (JSON)

```json
{
  "eventId": "e37d0b80-c74a-4da5-b4e5-1b0db6c3f62a"
}
```

## Authentication & Authorization

<!-- Remaining sections mirror original English content; Japanese fragments eliminated. -->

## Appendix A. Pagination & Listing Guidance (Optional)

> NOTE: Centralized detailed guidance for Appendices A–H lives in `appendices-common.md`. Use `appendix-author-checklist.md` to verify completeness and consistency; do not replicate full guidance here—propose edits in the shared fragment instead.

Standardize cursor-based pagination: opaque base64 cursor, `limit` (<=100), default sort (ULID ascending or created_at desc). Provide sample request/response placeholders.
Guidance: Explain cursor composition, validation rules, empty/terminal page behavior, and max limit enforcement.

## Appendix B. Outbox Retention & DLQ Handling (Optional)

Retention window (default 7 days), purge job schedule, DLQ thresholds (size, age), metrics placeholders, replay procedure outline.
Guidance: Document purge cron, DLQ alert metrics & thresholds, replay commands, and required post-replay verification checks.

## Appendix C. Testing Strategy

Test layers inventory (Unit, Component, Contract REST, Contract Event, Integration, Performance, Chaos, Security, Privacy). Risk→Test matrix placeholder.
Guidance: Map each top 5 risks to at least one automated suite; define coverage %, performance SLO assertions, and nightly vs PR scope.

## Appendix D. Feature Flags Summary

Table placeholder: Flag | Purpose | Type (FEAT/OPS/SAFE) | Default | Metrics | Rollback Trigger | Owner | Sunset Date.
Guidance: Include owner, Jira link, leading KPI & guardrail metric, expiry (<=90 days) and removal plan note.

## Appendix E. Configuration Properties

Table placeholder: Property | Default | Range/Enum | Purpose | Change Strategy | Sensitive (Y/N) | Source (AppConfig/env/secret).
Guidance: Indicate if hot-reloadable, masking requirements, and rollback instructions for impactful settings.

## Appendix F. Security & Data Classification

Classification table placeholder plus Threat Matrix (Threat | Vector | Mitigation | Residual Risk | Review Date).
Guidance: Reference central taxonomy, note compensating controls, and schedule periodic review date.

## Appendix G. Resilience Overrides & Capacity Baselines

Timeout/retry/circuit breaker table; fallback behavior list; peak RPS & concurrency baseline placeholders.
Guidance: Justify timeout formula (p95 * factor), capture load test evidence link, and list degradation behaviors.

## Appendix H. DLQ / Outbox Triage Runbook (Optional)

Detection metrics, triage workflow, decision tree, replay script steps, communication & closure checklist placeholders.
Guidance: Provide escalation thresholds, incident communication template reference, replay monitoring KPIs, closure criteria.

<!-- END OF TRANSLATED TEMPLATE -->
