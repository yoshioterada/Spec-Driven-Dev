# Support Service Detailed Design Specification

## 1. Service Overview

### 1.1 Purpose and Responsibility Scope

The Support Service orchestrates customer and staff case management across defects, delivery exceptions, tuning issues, and general inquiries.
It owns the canonical support case ledger, manages SLA timers, automates escalation workflows, and coordinates remediation with Delivery, Sales, Payment, and Notification services.
The service applies LangChain4j 1.6.0 pipelines to enrich case triage, suggest responses, and summarize histories while respecting privacy controls.
It persists immutable audit trails, brokers attachment metadata stored in Azure Blob, and emits lifecycle events that keep analytics, notification, and loyalty follow-up processes synchronized.
Refund execution, RMA logistics, and proactive campaign decisions remain in their respective bounded contexts.

### 1.2 Architectural Principles

- Enforce CQRS separation between command-side case mutations and read-optimized projections powering agent consoles and customer portals.
- Guarantee at-least-once propagation of `Support.*` events through transactional outbox publishing and resilient dispatchers.
- Embed saga coordination with Delivery, Sales, and Returns services to synchronize remediation workflows without cross-service locks.
- Apply LangChain4j 1.6.0 inference behind feature flags, bulkhead executors, and strict prompt redaction to guard against latency spikes and PII leakage.
- Uphold security-by-design: hashed user identifiers, encrypted note content, HMAC-signed events, and Azure Key Vault-backed secrets.
- Favor progressive delivery via feature flags (`FEAT_SUPPORT_AI_CLASSIFICATION`, `SAFE_SUPPORT_READ_ONLY_MODE`) with telemetry guardrails and rollback plans.

### 1.3 Technology Stack

| Technology Item | Selected Technology | Usage |
| --- | --- | --- |
| Language & Runtime | Java 21 (LTS) | Core service implementation leveraging virtual threads for concurrent workflows |
| Framework | Spring Boot 3.5.6 | REST API, event listeners, configuration, actuator endpoints |
| AI Orchestration | LangChain4j 1.6.0 + Azure OpenAI GPT-4o-mini | Case triage classification, response suggestion, summarization |
| Persistence | PostgreSQL 16 (support schema) | Support case aggregates, notes, SLA timers, outbox |
| Blob Storage | Azure Blob Storage | Attachment binary storage referenced via metadata |
| Cache | Redis 7.2 | Idempotency keys, SLA timer queue, hot projections |
| Messaging | Azure Service Bus Premium | Consumes Delivery, Sales, Returns events; publishes `Support.*` lifecycle events |
| Search Projection | Azure Cognitive Search (optional) | Indexed case history for staff lookup and AI retrieval context |
| Feature Flags | Azure App Configuration | Governs AI classification, redaction pipeline, read-only safety mode |
| Secrets | Azure Key Vault + Managed Identity | Stores encryption keys, AI credentials, blob SAS signing key |
| Observability | OpenTelemetry, Micrometer, Azure Monitor, Grafana | Distributed tracing, metrics, structured logging |
| CI/CD | Maven BOM, GitHub Actions, FluxCD | Build, security scanning, governed deployment |

## 2. Event-Driven Architecture Design

### 2.1 Architecture Overview

Support Service ingests events from Delivery, Sales, Payment, Returns, and Notification contexts to open or update cases automatically, ensuring customer-impact incidents reach the correct queue with the right SLA.
Command handlers persist case mutations and enqueue outbox records atomically.
Redis-backed projections deliver low-latency case summaries to portals, while LangChain4j flows run in isolated executors to enrich triage.
A dispatcher publishes signed `Support.*` events to Azure Service Bus, enabling Notification, Analytics, and Loyalty services to react.
Saga orchestrators coordinate downstream remediation (e.g., reshipments) without blocking user-facing requests.

```mermaid
graph TD
  subgraph Incoming Topics
    FulfillmentTopic[Azure Service Bus<br/>Fulfillment topic] -->|Fulfillment.Shipment.ExceptionRaised| EventGateway
    ReturnTopic[Azure Service Bus<br/>Returns topic] -->|Return.RMA.Created| EventGateway
    SalesTopic[Azure Service Bus<br/>Order topic] -->|Order.Order.Cancelled| EventGateway
    PaymentTopic[Azure Service Bus<br/>Payment topic] -->|Payment.Payment.RefundFailed| EventGateway
  end
  EventGateway --> CmdHandlers[Support Command Handlers]
  CmdHandlers --> PG[(PostgreSQL support)]
  CmdHandlers --> RedisCache[Redis Projection Cache]
  CmdHandlers --> Outbox[(Outbox Events)]
  Outbox --> Dispatcher[Outbox Dispatcher]
  Dispatcher -->|Support.* events| SupportTopic[Azure Service Bus<br/>Support topic]
  SupportTopic --> NotificationSvc[Notification Service]
  SupportTopic --> AnalyticsSvc[Analytics Service]
  SupportTopic --> LoyaltySvc[Loyalty/Compensation]
  CmdHandlers --> LangChainExec[LangChain4j Executors]
  LangChainExec --> AzureOpenAI[Azure OpenAI GPT-4o-mini]
```

### 2.2 Data Ownership & Segregation Design

| Service | Data Ownership | Responsibility Scope | Stored Data |
| --- | --- | --- | --- |
| Support Service | Support cases, notes, SLA timers, AI triage state | Intake, classification, escalation, audit logging | `support_case`, `support_case_note`, `support_case_attachment`, `support_case_sla_timer`, `outbox_event` |
| Delivery Service | Shipment ledger | Delivery milestones, exception telemetry | `shipment`, `shipment_event` |
| Sales Management Service | Order aggregates | Order cancellations, compensation decisions | `order`, `order_adjustment` |
| Returns/RMA Service | Return workflows | RMA lifecycle, inspection status | `rma_request`, `inspection_result` |
| Notification Service | Messaging state | Case notification delivery, retries | `notification_job`, `channel_status` |
| Analytics Service | Analytical warehouse | Case KPI dashboards, SLA performance | Data lake / Synapse tables |

### 2.3 Event Design

#### 2.3.1 Consumed Events (Incoming Events)

| Event Name | Source | Payload Summary | Processing Logic |
| --- | --- | --- | --- |
| `Fulfillment.Shipment.ExceptionRaised` | Delivery Service | Shipment ULID, exception type, ETA delta, carrier details | Open or update case with shipment context, schedule SLA timers, notify ops |
| `Return.RMA.Created` | Returns Service | RMA id, customer hash, defect type, related order | Auto-create case linked to RMA for coordination, attach inspection requirements |
| `Return.RMA.Approved` | Returns Service | RMA id, approval outcome, compensation plan | Update case status, trigger Notification message, schedule closure timer |
| `Order.Order.Cancelled` | Sales Management | Order id, cancellation reason, compensation hints | Create case if cancellation due to support issue, ensure loyalty adjustment audit |
| `Payment.Payment.RefundFailed` | Payment Cart Service | Payment intent id, failure reason, retry window | Escalate case with finance queue, set SLA for retry notification |
| `Notification.Message.DeadLettered` | Notification Service | Message id, channel, failure detail, correlation ids | Log communication failure note, requeue notification via saga step |
| `Recommendation.Model.InferenceLogged` | AI Advise Service | Model name, prompt hash, feedback rating | Feed AI quality metrics, adjust feature flag thresholds |

#### 2.3.2 Published Events (Outgoing Events)

| Event Name | Destination | Payload Summary | Emission Timing |
| --- | --- | --- | --- |
| `Support.Case.Opened` | Notification, Analytics, Loyalty | Case ULID, category, severity, user hash, SLA deadlines | Immediately after case persistence |
| `Support.Case.Assigned` | Workforce Mgmt, Analytics | Case ULID, assignee hash, queue, assignment reason | When case assignment changes |
| `Support.Case.NoteAdded` | Analytics, Audit, Notification | Case ULID, note id, visibility, author hash, redaction status | After note saved and encrypted |
| `Support.Case.Escalated` | Delivery, Sales, Notification | Case ULID, new escalation level, trigger reason, SLA clock | On escalation command completion |
| `Support.Case.SLABreachImminent` | Notification, Ops Dashboard | Case ULID, SLA type, remaining minutes | Scheduler detects threshold (<15m remaining) |
| `Support.Case.SLABreached` | Analytics, Ops Dashboard | Case ULID, SLA type, breach timestamp | SLA breach occurs |
| `Support.Case.Closed` | Notification, Analytics, Loyalty | Case ULID, resolution code, closed timestamp | When closure command succeeds |
| `Support.Case.AISummaryGenerated` | Analytics, Knowledge Base | Case ULID, summary id, model info, token usage | After LangChain4j summarization completes |

## 3. Overall Architecture Design

### 3.1 Layered Architecture

Support Service adheres to a hexagonal architecture where REST controllers and event listeners convert external requests into application commands.
Application services coordinate domain services responsible for case lifecycle logic, SLA computation, AI triage orchestration, and escalation policies.
Persistence adapters isolate PostgreSQL repositories, Redis caches, and Azure Blob clients, while integration adapters encapsulate Service Bus publishing and LangChain4j execution.
Observability, feature flag evaluation, and security interceptors are injected from the shared platform starter to keep traces, metrics, and authentication consistent.

```mermaid
graph TD
  Ingress[REST Controllers<br/>Event Listeners] --> AppServices[Application Services]
  AppServices --> Domain[Domain Services & Aggregates]
  Domain --> PersistenceAdapters[PostgreSQL / Redis / Blob Ports]
  Domain --> IntegrationAdapters[LangChain4j / Service Bus Ports]
  PersistenceAdapters --> Datastores[(PostgreSQL & Redis)]
  PersistenceAdapters --> Blob[(Azure Blob Storage)]
  IntegrationAdapters --> LangChain[LangChain4j 1.6.0]
  IntegrationAdapters --> ServiceBus[Azure Service Bus]
  AppServices --> OutboxPublisher[Outbox Publisher]
  OutboxPublisher --> ServiceBus
  Shared[Security / Observability / Flags] -.-> Ingress
  Shared -.-> AppServices
  Shared -.-> Domain
```

### 3.2 Inter-Component Interaction

REST controllers validate Entra ID scopes and `Idempotency-Key` headers before invoking application services.
Event listeners deserialize incoming Service Bus messages, apply schema validation, and dispatch commands through the same application layer to preserve invariants.
Application services orchestrate domain services for classification, SLA scheduling, and escalation, calling repositories within transactions and appending outbox records.
AI enrichment uses dedicated `CaseAIService` to invoke LangChain4j chains with sanitized prompts.
Redis projections update low-latency dashboards, while outbox dispatchers publish events asynchronously.
Structured logging captures trace ids, hashed user ids, and SLA metadata for downstream observability.

```mermaid
graph TD
  Controller[CaseController] --> Validator[Request Validator]
  Validator --> AppSvc[CaseApplicationService]
  EventListener[SupportEventListener] --> AppSvc
  AppSvc --> DomainSvc[CaseDomainService]
  AppSvc --> SLASvc[SLASchedulerService]
  AppSvc --> AISvc[CaseAIService]
  DomainSvc --> CaseRepo[(SupportCaseRepository)]
  DomainSvc --> NoteRepo[(CaseNoteRepository)]
  SLASvc --> RedisTimers[(Redis Timer Queue)]
  AISvc --> LangChainExec[LangChain4j Executors]
  AppSvc --> OutboxRepo[(OutboxRepository)]
  OutboxRepo --> Dispatcher[Outbox Dispatcher]
  Dispatcher --> ServiceBus
```

## 4. UML Diagram Design

### 4.1 Class Diagrams

#### 4.1.1 Entity Classes

`SupportCase`, `CaseNote`, `CaseAttachment`, and `CaseSLATimer` are aggregate components persisted atomically. Notes store encrypted blobs referenced via storage keys, while SLA timers maintain thresholds for response and resolution. Versioning enables optimistic locking.

```mermaid
classDiagram
  class SupportCase {
    +ULID caseId
    +String userHash
    +String category
    +Severity severity
    +CaseStatus status
    +Instant openedAt
    +Instant? closedAt
    +Instant responseDueAt
    +Instant resolutionDueAt
    +String currentAssigneeHash
    +int escalationLevel
    +List~CaseNote~ notes
    +List~CaseAttachment~ attachments
  }
  class CaseNote {
    +ULID noteId
    +ULID caseId
    +String authorHash
    +NoteVisibility visibility
    +String contentHash
    +String blobKey
    +Instant createdAt
  }
  class CaseAttachment {
    +ULID attachmentId
    +ULID caseId
    +String fileName
    +String mediaType
    +String storageKey
    +long sizeBytes
    +String checksum
  }
  class CaseSLATimer {
    +ULID timerId
    +ULID caseId
    +SLAType type
    +Instant dueAt
    +TimerStatus status
  }
  SupportCase "1" o-- "*" CaseNote
  SupportCase "1" o-- "*" CaseAttachment
  SupportCase "1" o-- "*" CaseSLATimer
```

#### 4.1.2 Service Classes

Service layer orchestrates commands, AI enrichment, and event publication. LangChain4j interactions are isolated in `CaseAIService` to simplify testing and feature flag control.

```mermaid
classDiagram
  class CaseApplicationService {
    +createCase(CreateCaseCommand)
    +addNote(AddNoteCommand)
    +escalateCase(EscalateCaseCommand)
    +closeCase(CloseCaseCommand)
    +assignCase(AssignCaseCommand)
  }
  class CaseDomainService {
    +apply(CreateCaseCommand)
    +apply(AddNoteCommand)
    +apply(EscalateCaseCommand)
    +apply(CloseCaseCommand)
    +apply(AssignCaseCommand)
  }
  class CaseAIService {
    +classifyCase(SupportCase)
    +suggestResponse(SupportCase, NoteDraft)
    +summarizeCase(SupportCase)
  }
  class SLASchedulerService {
    +scheduleTimers(SupportCase)
    +handleTimerTick(SLATimerTick)
  }
  class OutboxPublisherService {
    +publish(SupportEvent)
  }
  CaseApplicationService --> CaseDomainService
  CaseApplicationService --> CaseAIService
  CaseApplicationService --> SLASchedulerService
  CaseApplicationService --> OutboxPublisherService
```

### 4.2 Sequence Diagrams

#### 4.2.1 Interaction Sequence with Delivery Service (Exception Handling)

When Delivery reports an exception, Support automatically opens a case, invokes AI triage, and informs Notification Service.

```mermaid
sequenceDiagram
  participant Delivery as Delivery Service
  participant SupportListener as SupportEventListener
  participant App as CaseApplicationService
  participant AI as CaseAIService
  participant Outbox as OutboxPublisher
  participant Notification as Notification Service
  Delivery->>SupportListener: Fulfillment.Shipment.ExceptionRaised
  SupportListener->>App: createCase(command)
  App->>AI: classifyCase(case)
  AI-->>App: categorySuggestion
  App->>Outbox: enqueue Support.Case.Opened
  Outbox-->>Notification: Support.Case.Opened
```

#### 4.2.2 Interaction Sequence with Returns Service (RMA Resolution)

Support coordinates with Returns to ensure inspection outcomes close the case appropriately.

```mermaid
sequenceDiagram
  participant Returns as Returns Service
  participant SupportListener as SupportEventListener
  participant App as CaseApplicationService
  participant SLA as SLASchedulerService
  participant Outbox as OutboxPublisher
  participant Analytics as Analytics Service
  Returns->>SupportListener: Return.RMA.Approved
  SupportListener->>App: closeCase(command)
  App->>SLA: cancelTimers(caseId)
  App->>Outbox: enqueue Support.Case.Closed
  Outbox-->>Analytics: Support.Case.Closed
```

## 5. ER Diagram Design

Support Service maintains normalized tables for cases, notes, attachments, SLA timers, and outbox events. Attachments store metadata only; raw bytes stay in Azure Blob Storage. Soft deletes are implemented via redaction events, not row removal, to preserve audit integrity.

### 5.1 Database Design

```mermaid
erDiagram
  SUPPORT_CASE ||--o{ SUPPORT_CASE_NOTE : has
  SUPPORT_CASE ||--o{ SUPPORT_CASE_ATTACHMENT : includes
  SUPPORT_CASE ||--o{ SUPPORT_CASE_SLA_TIMER : monitors
  SUPPORT_CASE {
    ulid case_id
    varchar user_hash
    varchar category
    varchar severity
    varchar status
    timestamp opened_at
    timestamp closed_at
    timestamp response_due_at
    timestamp resolution_due_at
    varchar current_assignee_hash
    smallint escalation_level
    varchar order_id
    varchar shipment_id
  }
  SUPPORT_CASE_NOTE {
    ulid note_id
    ulid case_id
    varchar author_hash
    varchar visibility
    varchar content_hash
    varchar blob_key
    timestamp created_at
  }
  SUPPORT_CASE_ATTACHMENT {
    ulid attachment_id
    ulid case_id
    varchar file_name
    varchar media_type
    varchar storage_key
    bigint size_bytes
    varchar checksum
    timestamp created_at
  }
  SUPPORT_CASE_SLA_TIMER {
    ulid timer_id
    ulid case_id
    varchar sla_type
    timestamp due_at
    varchar status
  }
  OUTBOX_EVENT {
    ulid event_id
    varchar aggregate_type
    ulid aggregate_id
    varchar event_type
    jsonb payload
    timestamp created_at
    timestamp dispatched_at
    smallint attempt
  }
```

### 5.2 Database Constraints & Index Design

| Table | Constraint / Index | Purpose |
| --- | --- | --- |
| `support_case` | `PRIMARY KEY (case_id)` | Aggregate identity |
| `support_case` | `UNIQUE (order_id) WHERE order_id IS NOT NULL` | Prevent duplicate cases per order default flow |
| `support_case` | `INDEX (status, severity)` | Dashboard filtering |
| `support_case` | `INDEX (response_due_at)` | SLA scheduler lookup |
| `support_case_note` | `INDEX (case_id, created_at)` | Timeline retrieval |
| `support_case_attachment` | `CHECK (size_bytes <= 25_000_000)` | Enforce attachment size limit |
| `support_case_sla_timer` | `INDEX (due_at, status)` | Efficient timer polling |
| `outbox_event` | `INDEX (dispatched_at)` | Monitor lag and purging |

## 6. RESTful API Endpoint Design

### 6.1 Case Management API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/support/cases` | Create support case (customer or staff) | Header: `Idempotency-Key`<br/>Body: userId?, orderId?, shipmentId?, category?, summary, description, attachments[] | 201 Case DTO (caseId, status, SLA, AI suggestions, traceId) |
| GET | `/api/v1/support/cases/{caseId}` | Retrieve case detail with timeline | Path: caseId | 200 Case detail DTO (notes, attachments metadata, SLA status) |
| PATCH | `/api/v1/support/cases/{caseId}` | Update severity, category, assignee | Path: caseId<br/>Body: severity?, category?, assigneeId? | 200 Case DTO |
| POST | `/api/v1/support/cases/{caseId}/notes` | Add note with visibility controls | Header: `Idempotency-Key`<br/>Body: content, visibility, attachments? | 201 Note DTO (noteId, visibility, redaction state) |
| POST | `/api/v1/support/cases/{caseId}:escalate` | Escalate case to next tier | Path: caseId<br/>Body: reason, targetTier? | 202 Accepted (new escalation level) |
| POST | `/api/v1/support/cases/{caseId}:close` | Close case with resolution summary | Path: caseId<br/>Body: resolutionCode, summary, customerVisible | 202 Accepted (closure scheduled) |
| POST | `/api/v1/support/cases/{caseId}/attachments:prepare` | Generate pre-signed upload URL | Path: caseId<br/>Body: filename, contentType, sizeBytes | 200 Upload instructions (URL, headers, expiry) |

### 6.2 SLA & Assignment API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/support/cases?status=&assignee=&cursor=&limit=` | List cases with cursor pagination | Query: status?, severity?, assignee?, cursor, limit≤100 | 200 Cursor page (items, nextCursor) |
| POST | `/api/v1/support/cases/{caseId}:assign` | Assign case to agent or queue | Path: caseId<br/>Body: assigneeId, queueId? | 202 Accepted |
| POST | `/api/v1/support/cases/{caseId}:snooze` | Snooze response SLA due to dependency | Path: caseId<br/>Body: snoozeReason, snoozeUntil | 202 Accepted |
| POST | `/api/v1/support/cases/{caseId}:resume` | Resume snoozed SLA timers | Path: caseId | 202 Accepted |
| POST | `/api/v1/support/cases/slas:tick` | Internal scheduler hook (idempotent) | Body: timerBatchId, timers[] | 204 No Content |

### 6.3 AI Assistance API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/support/cases/{caseId}:ai-classify` | Trigger LangChain4j classification (staff override) | Path: caseId<br/>Body: promptContext? | 202 Accepted (suggested category/severity) |
| POST | `/api/v1/support/cases/{caseId}:ai-summarize` | Generate AI summary for handoff | Path: caseId<br/>Body: summaryLength?, language? | 202 Accepted (summary reference) |
| POST | `/api/v1/support/cases/{caseId}:ai-reply` | Suggest reply draft | Path: caseId<br/>Body: noteDraft | 200 Suggestion DTO (draftText, confidence, tokenUsage) |

## 7. Implementation Class Design

### 7.1 REST Resource Classes

#### 7.1.1 CaseController

Handles public and authenticated staff endpoints for case lifecycle operations, enforcing scope checks, idempotency guards, and Problem+JSON error responses. AI endpoints are gated by feature flags and rate limits.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `createCase` | Create new case and kickoff AI triage | `CreateCaseRequest`, `Idempotency-Key` | `CaseResponse` | Validates payload, calls `CaseApplicationService.createCase`, returns DTO |
| `getCase` | Fetch case with timeline | `caseId` | `CaseResponse` | Loads projection, handles 404, ensures viewer has access |
| `updateCase` | Change severity/category/assignee | `caseId`, `UpdateCaseRequest`, `If-Match` | `CaseResponse` | Applies optimistic locking, writes outbox event |
| `addNote` | Append note with optional AI suggestion | `caseId`, `AddNoteRequest`, `Idempotency-Key` | `NoteResponse` | Stores encrypted note, triggers Notification if external visibility |
| `escalateCase` | Escalate to next tier | `caseId`, `EscalateCaseRequest` | `ResponseEntity<Void>` | Validates escalation policy, schedules SLA adjustments |
| `closeCase` | Close case with resolution | `caseId`, `CloseCaseRequest` | `ResponseEntity<Void>` | Calls domain service, publishes closure event |

#### 7.1.2 SLAController (Internal)

Provides internal hooks for scheduler processes and observability dashboards.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `listSlaTimers` | Inspect upcoming timers | `PageRequest` | `SlaTimerPage` | Queries repository with status filters |
| `triggerTick` | Process batch of due timers | `SlaTickRequest` | `ResponseEntity<Void>` | Delegates to scheduler service for idempotent handling |
| `snoozeTimer` | Snooze specific timer | `caseId`, `timerId`, `SnoozeRequest` | `ResponseEntity<Void>` | Updates timer row, logs audit event |

### 7.2 Application Service Classes

#### 7.2.1 CaseApplicationService

Coordinates command execution, AI enrichment, SLA scheduling, and outbox emission. Ensures transactional integrity and publishes metrics.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `createCase` | Create aggregate and emit events | `CreateCaseCommand` | `SupportCase` | Persists case, triggers AI classification, schedules SLA |
| `addNote` | Append note to case | `AddNoteCommand` | `SupportCase` | Adds note, handles attachments, publishes `Support.Case.NoteAdded` |
| `escalateCase` | Elevate case | `EscalateCaseCommand` | `SupportCase` | Updates escalation level, updates SLA timers, emits event |
| `assignCase` | Assign to agent | `AssignCaseCommand` | `SupportCase` | Validates agent availability, records assignment, publishes event |
| `closeCase` | Close case gracefully | `CloseCaseCommand` | `SupportCase` | Marks closed, cancels timers, issues closure event |

#### 7.2.2 CaseQueryService

Serves read-side projections for dashboards and portals, sourcing from optimized views or Redis cache.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `getCaseDetail` | Load case with notes | `caseId` | `CaseView` | Aggregates relational data, ensures redaction |
| `listCases` | Cursor-based listing | `CaseFilter`, `Cursor` | `CasePage` | Applies filtering, uses cache fallback |
| `searchCases` | Text search integration | `SearchQuery` | `CaseSearchResult` | Queries Cognitive Search index |

### 7.3 Domain Service Classes

#### 7.3.1 SLASchedulerService

Maintains SLA timers with Redis structures, handles drift monitoring, and emits breach events via outbox.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `scheduleTimers` | Create response and resolution timers | `SupportCase` | `void` | Calculates deadlines, stores Redis ZSET entries |
| `processDueTimers` | Handle due timers batch | `List<SLATimer>` | `void` | Publishes breach events, updates DB status, increments metrics |
| `snoozeTimer` | Pause SLA | `SlaSnoozeCommand` | `void` | Adjusts dueAt, records audit note |

#### 7.3.2 CaseAIService

Encapsulates LangChain4j orchestration with sanitized prompts, guardrails, and feature flags.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `classifyCase` | Predict category/severity | `SupportCase` | `ClassificationResult` | Calls chain with context vectors, returns suggestion |
| `suggestResponse` | Draft reply text | `SupportCase`, `NoteDraft` | `ReplySuggestion` | Executes prompt with guardrails, redacts PII, monitors latency |
| `summarizeCase` | Produce summary | `SupportCase` | `SummaryResult` | Generates bullet summary for handoff, stores reference |

### 7.4 Repository Classes

#### 7.4.1 SupportCaseRepository

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `save` | Persist aggregate | `SupportCase` | `SupportCase` | Uses optimistic locking version column |
| `findById` | Load aggregate | `ULID caseId` | `Optional<SupportCase>` | Joins notes lazily to avoid eager loading |
| `findByStatusAndSeverity` | Filter for dashboard | `CaseStatus`, `Severity`, `Pageable` | `Page<SupportCase>` | Index-backed query |

#### 7.4.2 CaseNoteRepository

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `save` | Persist note | `CaseNote` | `CaseNote` | Stores encrypted blob reference, writes audit trail |
| `findByCaseIdOrderByCreatedAt` | Load timeline | `ULID caseId` | `List<CaseNote>` | Streamed to avoid loading entire history |
| `deleteContent` | Redact note content | `ULID noteId` | `void` | Replaces blob with tombstone, retains hashes |

### 7.5 Event Processing Classes

#### 7.5.1 SupportEventListener

Consumes Service Bus topics, validates schema, and routes to application commands. Each handler idempotently skips duplicates via Redis keys.

| Method | Description | Parameters | Return Value | Event Handling |
| --- | --- | --- | --- | --- |
| `onShipmentException` | Handle delivery exception | `FulfillmentShipmentExceptionEvent` | `void` | Creates case, attaches shipment context |
| `onRmaCreated` | Handle new RMA | `ReturnRmaCreatedEvent` | `void` | Links case to RMA, schedules inspections |
| `onRefundFailed` | Handle payment refund failures | `PaymentRefundFailedEvent` | `void` | Escalates finance queue, logs note |

#### 7.5.2 SupportEventPublisher

Publishes domain events from outbox using resilient retries and circuit breakers.

| Method | Description | Parameters | Return Value | Event Publication |
| --- | --- | --- | --- | --- |
| `publishPendingEvents` | Dispatch outbox batch | `int batchSize` | `void` | Loads events, signs payloads, publishes with retry |
| `publishCaseOpened` | Publish specific event | `SupportCase` | `void` | Creates envelope, sets schema version, writes audit log |

## 8. Integration Design with Other Microservices

### 8.1 Integration Architecture

Support integrates asynchronously with Delivery, Sales, Returns, Payment, Notification, and AI Advise services using Service Bus topics. Synchronous REST calls are limited to retrieving enriched data (e.g., current shipment status) via BFF proxies. Integration follows schema-registry validated envelopes, hashed identifiers, and correlation id propagation.

```mermaid
sequenceDiagram
  participant Delivery
  participant Returns
  participant Payment
  participant Support
  participant Notification
  participant Analytics
  Delivery->>Support: Fulfillment.Shipment.ExceptionRaised
  Returns->>Support: Return.RMA.Created
  Payment->>Support: Payment.Payment.RefundFailed
  Support->>Notification: Support.Case.Opened
  Support->>Analytics: Support.Case.SLABreached
  Support->>Delivery: Support.Case.Escalated (event)
```

Principles of Integration:

- Asynchronous first with at-least-once delivery and idempotent consumers.
- Mutual TLS enforced via Service Bus SAS policies and Entra ID tokens.
- Correlation ids (`traceparent`, `correlation_id`) propagated end-to-end across events and logs.
- Payloads exclude raw PII; hashed identifiers and references are used instead.
- Feature flags govern optional integrations (e.g., AI summarization fan-out) with staged rollouts.

### 8.2 Event Integration Flows

#### 8.2.1 Integration During Delivery Exception Processing

LangChain4j-enhanced triage automates classification and ensures customer notification.

```mermaid
flowchart TD
  ExceptionRaised[Fulfillment.Shipment.ExceptionRaised] --> OpenCase[Create Support Case]
  OpenCase --> AIClassify[AI Classification (LangChain4j)]
  AIClassify --> AssignQueue[Assign Queue & SLA]
  AssignQueue --> PublishEvent[Publish Support.Case.Opened]
  PublishEvent --> NotifyCustomer[Notification Service]
  AssignQueue --> DeliveryUpdate[Publish Support.Case.Escalated optional]
```

#### 8.2.2 Integration During RMA Resolution

```mermaid
flowchart TD
  RmaCreated[Return.RMA.Created] --> CreateCase
  CreateCase --> AwaitInspection[Await Inspection result]
  AwaitInspection --> RmaApproved[Return.RMA.Approved]
  RmaApproved --> CloseCase
  CloseCase --> PublishClosure[Publish Support.Case.Closed]
  PublishClosure --> LoyaltyAdjust[Loyalty Service compensation audit]
  PublishClosure --> AnalyticsUpdate[Analytics SLA metrics]
```

### 8.3 Data Consistency Assurance

#### 8.3.1 Event Ordering Guarantees

- Outbox dispatcher publishes events in ULID order to preserve per-case sequencing.
- Consumers rely on natural keys (`case_id`, `note_id`) for idempotent processing.
- Service Bus sessions group events per case for Notification fan-out ordering.

#### 8.3.2 Cache Consistency Management

Redis projections invalidate or update within the same transaction as DB commits. A background reconciler compares Redis state with PostgreSQL every 5 minutes, addressing drift.

```mermaid
flowchart TD
  PersistChange[Persist case change] --> UpdateRedis[Update Redis projection]
  PersistChange --> EnqueueOutbox
  EnqueueOutbox --> PublishEvent
  PublishEvent --> NotifyConsumers
  NotifyConsumers --> CacheInvalidate[Consumers refresh caches]
```

| Field | Update Timing | Consistency Check |
| --- | --- | --- |
| Case summary projection | Within transaction via Redis pipeline | Weekly reconciliation job |
| SLA countdown | Redis ZSET update on change | Drift metric `support.scheduler.drift.seconds` |
| AI classification | Stored after classification invocation | Confidence threshold monitor with fallback |

### 8.4 Integration Error Handling

#### 8.4.1 Error Handling Strategy

- Retry transient Delivery/Returns event consumption with exponential backoff (100ms, 300ms, 700ms + jitter).
- Circuit breaker around AI inference; fallback to rules-based classification when open.
- DLQ processing runbook triggers for events failing >5 times, with manual replay tooling.
- SAFE flag `SAFE_SUPPORT_READ_ONLY_MODE` halts mutations during incidents.

#### 8.4.2 Data Repair / Recovery Functions

| Function | Description | Execution Method |
| --- | --- | --- |
| `replayOutboxDlq` | Replay failed outbox events | Admin CLI / scheduled job |
| `rebuildCaseProjection` | Rebuild Redis projection from DB | Batch job using paginated queries |
| `redactSensitiveNote` | Redact note content upon audit finding | Admin REST endpoint (with dual approval) |
| `restoreAttachment` | Restore attachment metadata post incident | Blob metadata sync script |

```mermaid
flowchart TD
  DetectIssue[Detect data inconsistency] --> IdentifyScope[Identify case scope]
  IdentifyScope --> ChooseTool[Select repair function]
  ChooseTool --> ExecuteRepair[Execute repair]
  ExecuteRepair --> Verify[Verify via audit metrics]
  Verify --> CloseIncident[Close incident & document]
```

## 9. Concrete Operational Integration Scenarios

### 9.1 Automated Delivery Delay Escalation

When carriers report delays, Support opens a case, triggers AI response drafting, and coordinates with Delivery for remediation.

```mermaid
flowchart TD
  DetectDelay[Carrier delay trigger] --> CaseOpen[Open support case]
  CaseOpen --> AISuggest[AI suggests response]
  AISuggest --> NotifyOps[Notify operations & customer]
  NotifyOps --> MonitorSLA[Monitor SLA timers]
  MonitorSLA --> CloseCase[Close case after resolution]
```

Detailed Steps:

1. Delivery publishes `Fulfillment.Shipment.ExceptionRaised` with delay metadata.
2. Support creates case, runs LangChain4j classification and reply suggestion.
3. Notification sends apology template with tracking details.
4. Delivery updates shipment; Support monitors SLA and escalates if unresolved.
5. Case closes upon delivery confirmation or compensation completion.

### 9.2 Defective Product Return Handling

```mermaid
flowchart TD
  CustomerInitiates[Customer initiates RMA] --> RmaEvent[Return.RMA.Created event]
  RmaEvent --> SupportCase[Support case opened]
  SupportCase --> Inspection[Inspection scheduled]
  Inspection --> CompensationDecision[Decision & compensation]
  CompensationDecision --> CloseCase[Close case & notify]
```

Detailed Steps:

1. Returns Service emits `Return.RMA.Created` with defect data.
2. Support links case to order and inventory SKU for quality tracing.
3. Warehouse inspection data updates notes; AI summarization prepares staff handoff.
4. Refund processed; if failure occurs, Payment event reopens case for finance escalation.
5. Case closure triggers loyalty compensation audit.

### 9.3 AI-Assisted Knowledge Base Enrichment

```mermaid
flowchart TD
  CaseClosed[Case closed with resolution] --> Summarize[AI summary generated]
  Summarize --> PublishSummary[Publish Support.Case.AISummaryGenerated]
  PublishSummary --> KnowledgeBase[Knowledge base ingestion]
  KnowledgeBase --> Review[Support lead review]
  Review --> Approve[Approve & publish article]
```

Detailed Steps:

1. Upon closure, Support triggers LangChain4j summarization to generate knowledge snippets.
2. Event consumed by AI Advise Service to enrich retrieval corpora.
3. Support leads review suggestions via admin UI before publishing to knowledge base.
4. Approved articles flagged for future AI prompts and support agent training.

### 9.x Summary

Operational scenarios illustrate Support’s coordination across Delivery, Returns, Payment, and AI Advise domains. Automated escalations, AI summarization, and compensation workflows rely on feature flags, telemetry, and resilient event-driven integrations to maintain SLA commitments during peak season.

## 10. Concurrency Control & Contention Handling

### 10.1 Control Design for Concurrent Requests

High-volume case creation, AI enrichment, and SLA timer updates can occur simultaneously. The service employs optimistic locking on aggregates, Redis-based idempotency keys, and queue-based SLA timer processing. Virtual threads isolate blocking AI calls, while bulkhead executors cap LangChain4j concurrency. Idempotent event consumers ensure duplicate events do not create duplicate cases.

#### 10.1.1 Responsibility Separation Principles

| Service | Responsibility Scope | Implementation Detail |
| --- | --- | --- |
| Support Service | Case ledger, SLA timers, AI enrichment | Optimistic locking, Redis ZSET timers, bulkhead executors |
| Delivery Service | Shipment events | Emits exceptions, expects event-driven compensation |
| Returns Service | RMA lifecycle | Provides status updates for case resolution |
| Payment Cart Service | Refund retries | Publishes refund failure events for escalation |
| Notification Service | Customer messaging | Consumes Support events, handles retries |

#### 10.1.2 Concurrency Control Implementation Approach

```mermaid
flowchart TD
  ReceiveCommand[Receive command/event] --> CheckIdempotency[Check Redis idempotency key]
  CheckIdempotency -->|Duplicate| ReturnExisting[Return existing case]
  CheckIdempotency -->|New| LoadAggregate[Load aggregate with version]
  LoadAggregate --> ApplyCommand[Apply domain logic]
  ApplyCommand --> Persist[Persist & update projections]
  Persist --> QueueTimers[Update SLA timers]
  QueueTimers --> PublishOutbox[Enqueue outbox]
```

#### 10.1.3 Database-Level Control

- `SELECT ... FOR UPDATE SKIP LOCKED` used in outbox batch polling to prevent contention.
- Liquibase migrations add partial indexes and constrained columns to prevent concurrent duplicates.
- Attachments stored with `CASEID` foreign key and `ON DELETE RESTRICT` to keep audit history.

##### Table Design Extensions

```sql
ALTER TABLE support_case
  ADD COLUMN version BIGINT NOT NULL DEFAULT 0,
  ADD CONSTRAINT chk_status CHECK (status IN ('OPEN', 'IN_PROGRESS', 'ESCALATED', 'RESOLVED', 'CLOSED'));

CREATE TABLE support_case_projection (
  case_id ULID PRIMARY KEY,
  summary JSONB NOT NULL,
  updated_at TIMESTAMPTZ NOT NULL
);
```

##### Atomic Update Query Patterns

```sql
UPDATE support_case
SET status = :status,
    escalation_level = :level,
    version = version + 1,
    updated_at = NOW()
WHERE case_id = :caseId
  AND version = :currentVersion;
```

### 10.2 Implementation Class Extensions

#### 10.2.1 CaseApplicationService Extensions

| Method | Description | Return Value | Concurrency Handling |
| --- | --- | --- | --- |
| `handleDuplicateCreate` | Detect duplicate creation attempts | `SupportCase` | Uses Redis key TTL 30m to reuse existing case |
| `handleOptimisticRetry` | Retry limited times on version conflict | `SupportCase` | Retries 3 times with jitter, otherwise returns 409 |

#### 10.2.2 SLASchedulerService Extensions

| Method | Description | Return Value | Concurrency Handling |
| --- | --- | --- | --- |
| `pollDueTimers` | Pull timers for processing | `List<SLATimer>` | Uses `FOR UPDATE SKIP LOCKED` to avoid contention |
| `scheduleVirtualThread` | Execute timer processing on virtual threads | `void` | Bounded executor ensures isolation |

#### 10.2.3 Contention Handling Flow

```mermaid
flowchart TD
  ConflictDetected[Optimistic lock failure] --> EvaluateRetry[Retry counter < 3?]
  EvaluateRetry -->|Yes| ReloadAggregate[Reload aggregate]
  ReloadAggregate --> ReapplyCommand[Reapply mutation]
  EvaluateRetry -->|No| EmitConflict[Return 409 Problem+JSON]
```

### 10.3 Error Handling Strategy

Conflict responses follow RFC7807 with trace id references. Recoverable errors instruct clients to retry with backoff, while AI failures degrade gracefully to rule-based classification.

```json
{
  "type": "https://ski-shop.example.com/problems/support-conflict",
  "title": "Support case update conflict",
  "status": 409,
  "detail": "The support case was modified by another session. Refresh and retry using the latest version.",
  "traceId": "00-9baf9872f5d14032a28bc4fb19c457de-142a3bfd61a4f8c1-01"
}
```

### 10.4 Performance Optimization

#### 10.4.1 Distributed Lock Using Redis

Short-lived Redis locks protect attachment metadata updates and AI prompt caches, with automatic expiry (<5 seconds) to avoid deadlocks. Lock contention metrics feed into Grafana dashboards.

```mermaid
flowchart TD
  AcquireLock[Acquire Redis lock] --> ExecuteOperation[Update attachment metadata]
  ExecuteOperation --> ReleaseLock[Release lock]
  AcquireLock -->|Failed| BackoffRetry[Backoff & retry]
```

#### 10.4.2 Queuing System

High-volume AI inference requests queue through bounded executors to prevent resource saturation. Batch summarization jobs run during off-peak hours using Spring Batch with virtual threads.

```mermaid
flowchart TD
  RequestAI[AI request received] --> EnqueueExecutor[Enqueue to bounded executor]
  EnqueueExecutor --> Worker[Virtual thread worker]
  Worker --> CallLLM[Invoke LangChain4j chain]
  CallLLM --> PersistResult[Persist AI artifact]
  PersistResult --> PublishEvent[Publish Support.Case.AISummaryGenerated]
```

## 11 Observability & Telemetry

### 11.1 Golden Signal Metrics

| Metric Name | Purpose | Type | Instrumentation | SLO / Threshold |
| --- | --- | --- | --- | --- |
| `support.case.create.latency.p95` | Measures end-to-end latency for `POST /support/cases` through persistence and outbox enqueue | Micrometer timer | Spring MVC filter + Micrometer timer exported via OpenTelemetry | p95 ≤ 900 ms; warn at 800 ms, page at 900 ms |
| `support.ai.inference.failure_rate` | Tracks LangChain4j chain failures/timeouts to trigger fallback | Counter / rate | LangChain4j interceptor increments Micrometer counter | Alert ≥ 3% over 5 minutes |
| `support.sla.timer.drift.seconds` | Monitors difference between scheduled SLA and actual processing | Gauge | SLASchedulerService records drift per timer batch | Alert when drift ≥ 60s for 3 batches |
| `support.outbox.dispatch.lag.p95` | Quantifies delay between case event creation and Service Bus publish | Distribution summary | Outbox dispatcher records `now - created_at` | Alert if p95 ≥ 45s for 10 minutes |
| `support.case.escalation.rate` | Watches escalation volume to detect systemic issues | Rate | Domain events increment Micrometer counter per category | Warn at ≥ 5% of open cases; alert at ≥ 8% |

### 11.2 Logging & Tracing

- Emit single-line JSON logs with `ts`, `level`, `service`, `traceId`, `spanId`, `caseId`, `userHash`, `queue`, `slaStatus`, and `message`; never log raw PII—hash using per-service salt.
- Redact prompt/response bodies before logging AI interactions; include `classification="PII"` tag when fields originate from protected data to enable downstream filtering.
- Propagate `traceparent`/`tracestate` headers across REST, Service Bus, and Azure Blob operations; include `correlation_id` sourced from upstream events in every `Support.*` envelope.
- Capture OpenTelemetry span events for `langchain.call`, `sla.scheduler.tick`, and `outbox.publish` to aid incident triage; configure 100% sampling for escalations and SLA breaches, 25% baseline elsewhere.

Example structured log:

```json
{"ts":"2025-09-30T03:12:44.507Z","level":"INFO","service":"support-service","traceId":"3a1c9d88b2c1470f9c6fe6bf3e59de44","spanId":"8f1e2b9a6cdf4521","caseId":"01J8PR9C7TA9JMT2H3K1G5X8V4","userHash":"d4a7c2","queue":"delivery-exceptions","slaStatus":"ON_TRACK","msg":"Case escalated to T2","escalationLevel":2}
```

### 11.3 Alerting & SLO Monitoring

| Signal | Detection Logic | Threshold | Alert Channel | Runbook |
| --- | --- | --- | --- | --- |
| Case create latency | Azure Monitor query on `support.case.create.latency.p95` | p95 > 900 ms for 2 consecutive 5-minute windows | PagerDuty (Support On-Call) | §14.1 |
| AI inference failure rate | `support.ai.inference.failure_rate` rolling rate | ≥ 3% for 5 minutes | PagerDuty + Teams #ai-watch | §14.2 |
| Outbox lag | `support.outbox.dispatch.lag.p95` | ≥ 45s for 10 minutes | PagerDuty | §14.3 |
| SLA timer drift | `support.sla.timer.drift.seconds` | ≥ 60s for 3 batches | Teams #support-ops | §14.1 |
| Escalation rate spike | `support.case.escalation.rate` | ≥ 8% of open cases in 10 minutes | Teams War Room | §14.1 |

Sample Kusto query for latency dashboard:

```kusto
customMetrics
| where name == "support.case.create.latency.p95"
| summarize AvgLatencyMs = avg(value) by bin(timestamp, 5m), dimensions.Queue
| order by timestamp desc
```

### 11.4 Synthetic Probes & Health Signals

- **Case creation synthetic (every 5 min):** Creates a masked test case via internal API, expects lifecycle completion < 1s and automatic closure; cleans up to keep ledger tidy.
- **AI classification probe (every 10 min):** Executes LangChain4j classification with canned prompt to validate chain availability, verifying safety filters respond correctly.
- **SLA timer heartbeat (every minute):** Scheduler publishes `support.sla.scheduler.heartbeat` metric; alerts if missing for 3 intervals.
- **Outbox loopback (every 2 min):** Sends signed `Support.Case.HealthCheck` envelope through diagnostics subscription to ensure signature validation and Service Bus connectivity.

## 12 Security, Privacy & Compliance

### 12.1 Identity & Access Control

- All REST endpoints validate Entra ID JWTs with `aud = support-api` and enforce scopes: `support.write`, `support.read`, and `support.ops` for repair tasks; internal admin APIs demand Conditional Access (MFA) and dual approval.
- Service-to-service access uses managed identities with Azure AD app roles; only Delivery, Returns, Payment, Notification, and Analytics are provisioned consumers on Support topics.
- Feature flags controlling AI behavior (`FEAT_SUPPORT_AI_CLASSIFICATION`, `SAFE_SUPPORT_READ_ONLY_MODE`) require Ops approval and generate audit events when toggled.
- Enforce ETag/`If-Match` headers on mutable endpoints to protect against concurrent edits and replay attempts.

### 12.2 Data Protection & Privacy

- Encrypt sensitive columns (notes, attachments metadata) using PostgreSQL pgcrypto with keys stored in Azure Key Vault; attachments stored in Blob Storage with per-object SAS and automatic 30-day retention policies.
- Replace PII with salted hashes in logs/events; prompts sent to LangChain4j remove personal identifiers and truncate chat history to minimize leakage.
- TLS 1.2+ enforced for all external calls; AI prompts include deterministic redaction pipeline that masks addresses, phone numbers, and order identifiers before invocation.
- Redis stores only operational metadata (case status, timer ticks) with 24-hour TTL; purge executed immediately upon case closure for non-operational keys.

### 12.3 Compliance & Auditability

- `support_case_note` retains hashed content even after redaction to satisfy SOC 2 evidence; redaction events recorded in audit log with actor hash and timestamp.
- Transactional outbox envelopes include `schema_version`, `signature`, and `trace_id` fields per ADR-0008; downstream consumers reject unsigned or mismatched payloads.
- Quarterly data retention job anonymizes cases older than 24 months, preserving aggregated metrics while purging attachments and personal context per ADR-0009.
- Audit events forwarded to Logging & Audit Service as `Audit.Support.EventLogged`, ensuring independent monitoring and tamper detection.

### 12.4 Threat Detection & Response

- Azure Sentinel rules detect anomalous note access patterns, repeated attachment downloads, or unusual feature flag toggles; triggers automatic enablement of `SAFE_SUPPORT_READ_ONLY_MODE` if risk score exceeds threshold.
- Monitor AI prompt pipeline for injection attempts; `support.ai.injection.detected` metric increments on guardrail hit and opens a security case if rate spikes.
- Rate-limit case creation per user hash (max 5/minute) to throttle abuse; repeated violations trigger CAPTCHA requirement and optional account lock.
- Annual penetration tests validate attachment upload path, AI endpoints, and event signature enforcement; findings tracked with remediation SLAs.

## 13 Testing Strategy

### 13.1 Test Matrix

| Test Type | Scope & Scenarios | Tooling | Coverage Expectations | Risks Mitigated |
| --- | --- | --- | --- | --- |
| Unit | Domain logic (SLA calculations, escalation rules, AI guardrails) | JUnit 5, AssertJ, Mockito | ≥ 85% statement coverage on domain modules | Prevent regression in case lifecycle and guardrails |
| Component / Slice | REST controllers, repositories, Redis projections, AI service stubs | Spring Boot Test slices, Testcontainers (PostgreSQL, Redis), WireMock for Service Bus | CRUD + escalation flows, idempotent event consumption | Serialization drift, persistence errors, idempotency regressions |
| Contract (REST + Async) | `Support.*` envelopes, Problem+JSON schemas | Spring Cloud Contract, Pact, JSON Schema validator | All public events and high-traffic REST endpoints | Consumer breakage, schema regressions |
| AI Safety & Quality | Prompt redaction, safety filter validation, fallback activation | LangChain4j test harness, pytest harness for guardrails | 100% coverage of redaction rules; zero prompt-injection regressions | Prompt leakage, unsafe AI outputs |
| Chaos / Resilience | AI latency spikes, Service Bus downtime, Redis eviction | Toxiproxy, Chaos Mesh, Resilience4j fault injection | Quarterly chaos day covering top 3 failure modes | Hidden coupling, unrecoverable SLA drift |
| Performance / Load | Case burst (1.5× peak), AI summarization batch, SLA scheduler throughput | k6, Gatling, Azure Load Testing | p95 create latency ≤ 900 ms; SLA backlog < 1k timers; AI queue < 200 pending | Peak season overload, timer starvation |

### 13.2 CI Enforcement & Quality Gates

- GitHub Actions pipeline executes unit → slice → contract tests, followed by AI safety harness; any failure blocks merge.
- OWASP Dependency Check, Trivy, and SpotBugs run per PR; high severity CVEs (CVSS ≥ 7) require remediation or documented exception with expiry in `SECURITY_EXCEPTIONS.md`.
- Contract test gate enforces additive-only changes to events; schema diff automation prevents removal of required properties or semantic changes.
- Staging smoke tests replay synthetic cases, validate AI fallback toggles, and ensure DLQs remain empty before progressive rollout.

## 14 Operational Runbooks

### 14.1 SLA Breach Surge or Scheduler Drift

**Trigger:** `support.case.create.latency.p95` > 900 ms or `support.sla.timer.drift.seconds` ≥ 60s.

1. Inspect Grafana dashboard for latency breakdown (API vs. scheduler); correlate with queue dimension to identify backlog source.
2. Check SLASchedulerService pod health and Redis connectivity; restart pod if heartbeat absent.
3. Temporarily scale scheduler workers via HPA and increase timer batch size to 200 while monitoring drift metric.
4. If Delivery-related backlog, coordinate with Delivery Ops to confirm upstream incidents; enable `SAFE_SUPPORT_READ_ONLY_MODE` if mutation throughput threatens data integrity.
5. Validate metrics return to baseline for 30 minutes; document root cause and create follow-up tasks (e.g., optimize query, adjust indexes).

### 14.2 AI Inference Degradation

**Trigger:** `support.ai.inference.failure_rate` ≥ 3% or AI latency > 2s sustained.

1. Review LangChain4j executor metrics and Azure OpenAI health; confirm circuit breakers not open.
2. Activate `SAFE_SUPPORT_AI_CLASSIFICATION` fallback to rules-based classification; disable AI reply suggestions to reduce load.
3. Capture sample prompts/responses (sanitized) for incident analysis; check guardrail logs for injection attempts.
4. Engage Azure OpenAI support if platform outage suspected; escalate to AI platform team internally.
5. Once stable, re-enable AI features in phased rollout (10% → 50% → 100%), monitor failure rate for 30 minutes, and log post-incident review.

### 14.3 Outbox Dispatcher Backlog

**Trigger:** `support.outbox.dispatch.lag.p95` ≥ 45s or Support topic DLQ > 10 messages.

1. Verify outbox dispatcher deployment health and logs for DB contention; ensure `FOR UPDATE SKIP LOCKED` queries are succeeding.
2. Run `replayOutboxDlq` for affected batch ids; capture trace ids in incident ticket.
3. Inspect PostgreSQL for long-running transactions locking `outbox_event`; terminate offending sessions after DBA approval.
4. Scale dispatcher replicas temporarily and reduce batch size to 50 to avoid lock starvation.
5. Confirm DLQ drained and lag metric below warning for 20 minutes before returning to normal scale; document preventive actions.

### 14.4 Attachment or Blob Storage Anomalies

**Trigger:** Spike in failed attachment uploads or Sentinel alert on Blob access anomalies.

1. Check Azure Storage metrics (throttles, auth failures); ensure SAS tokens valid and key rotation not in progress.
2. Confirm Redis attachment locks releasing correctly; flush orphaned locks if necessary.
3. Suspend external attachment uploads via feature flag if compromise suspected; inform Support agents of manual workaround.
4. Run `restoreAttachment` script for impacted cases to resync metadata; verify checksums.
5. Coordinate with security team to review Sentinel logs, rotate SAS signing key, and update incident record.

## 15 Summary

Support Service delivers resilient case management by combining CQRS, transactional outbox, and saga integration with Delivery, Returns, and Payment domains. LangChain4j 1.6.0 enriches triage and summarization behind robust guardrails, while SLA timers and structured observability preserve customer commitments. Feature flags, bulkhead isolation, and automated repair tooling ensure the service scales through peak season incidents without compromising security or data integrity.

## 16 References

| Link Name | URL | Description |
| --- | --- | --- |
| LangChain4j 1.6.0 Release | [https://github.com/langchain4j/langchain4j/releases/tag/v1.6.0](https://github.com/langchain4j/langchain4j/releases/tag/v1.6.0) | Reference for AI orchestration features |
| Azure Service Bus Messaging | [https://learn.microsoft.com/azure/service-bus-messaging/service-bus-messaging-overview](https://learn.microsoft.com/azure/service-bus-messaging/service-bus-messaging-overview) | Managed messaging overview |
| OpenTelemetry Java Instrumentation | [https://github.com/open-telemetry/opentelemetry-java-instrumentation](https://github.com/open-telemetry/opentelemetry-java-instrumentation) | Tracing and metrics toolkit |
| Azure Key Vault Authentication | [https://learn.microsoft.com/azure/key-vault/general/authentication](https://learn.microsoft.com/azure/key-vault/general/authentication) | Managed identity secret access |
| RFC 7807 Problem Details | [https://datatracker.ietf.org/doc/html/rfc7807](https://datatracker.ietf.org/doc/html/rfc7807) | Standard error response format |
| Redis Sorted Sets | [https://redis.io/docs/latest/develop/data-types/sorted-sets/](https://redis.io/docs/latest/develop/data-types/sorted-sets/) | Timer queue pattern |
| Azure App Configuration Feature Flags | [https://learn.microsoft.com/azure/azure-app-configuration/concept-feature-management](https://learn.microsoft.com/azure/azure-app-configuration/concept-feature-management) | Feature flag governance |
| ADR-0008 Event Signing Rollout | `OLD/adr/ADR-0008-event-signing-rollout.md` | Event signing requirements |
| ADR-0009 Data Anonymization Strategy | `OLD/adr/ADR-0009-data-anonymization-strategy.md` | PII handling guidelines |
| Ski Shop Platform Spec | `design-docs/ski-shop-spec.md` | Platform-wide architecture baseline |
