# AI Advise Service Detailed Design Specification

## 1. Service Overview

### 1.1 Purpose and Responsibility Scope

The AI Advise Service delivers personalized gear and resort guidance experiences that complement transactional
workflows across the Ski Shop platform. It synthesizes product metadata, user behavior, loyalty tiers, inventory
availability, and external weather feeds to recommend optimal equipment bundles, sizing, and waxing intervals. The
service brokers conversational and embedded recommendation flows to storefront and staff tools while capturing
feedback loops that continuously retrain profiling vectors. Operational scope includes managing proprietary
embeddings, orchestrating LangChain4j 1.6.0 pipelines, persisting advisory outcomes, and publishing inference
telemetry. Traditional search, order lifecycle, and pricing decisions remain owned by other bounded contexts.

### 1.2 Architectural Principles

- Harmonize recommendations with near-real-time availability data to avoid suggesting out-of-stock items or unsafe resort conditions.
- Enforce strict separation between command ingestion (profile enrichment, feedback) and read-optimized guidance APIs using CQRS projections.
- Operate LangChain4j chains within circuit breakers, timeout guards, and bulkhead pools to shield upstream channels from LLM latency spikes.
- Persist inference artifacts via transactional outbox to guarantee `Recommendation.*` events reach downstream analytics and support tools.
- Respect privacy by hashing user identifiers in logs, limiting PII in prompts, and sourcing secrets exclusively from Azure Key Vault.
- Gate emergent AI experiences (e.g., conversational coach) behind feature flags such as `FEAT_RECO_CONCIERGE` with progressive rollout metrics.

### 1.3 Technology Stack

| Technology Item | Selected Technology | Usage |
| --- | --- | --- |
| Language & Runtime | Java 21 (LTS) | Core implementation with virtual threads for concurrent prompt orchestration |
| Framework | Spring Boot 3.5.6 | REST layer, configuration, actuator, resilience policies |
| AI Orchestration | LangChain4j 1.6.0 | Chain building, tool routing, prompt templating, Azure OpenAI adapters |
| Vector Store | Azure OpenAI Vector Store + Azure Cognitive Search hybrid | Stores embeddings for gear/spec corpora and behavioral contexts |
| Persistence | PostgreSQL 16 (aiadv schema) | Feature profiles, inference ledger, feedback queue, outbox |
| Cache | Redis 7.2 | Low-latency recommendation projections, prompt cache, idempotency keys |
| Messaging | Azure Service Bus Premium | Consumes domain events, publishes `Recommendation.*` telemetry |
| External Integrations | Azure OpenAI GPT-4o-mini, Snow/Weather APIs | Model inference, resort condition ingestion |
| Observability | OpenTelemetry, Micrometer, Azure Monitor | Traces, metrics, structured logs, inference latency dashboards |
| Secrets & Flags | Azure Key Vault, Azure App Configuration | Protects API keys, controls feature flag rollout |
| CI/CD | Maven BOM, GitHub Actions, FluxCD | Build, CVE scanning, policy-as-code deployment |

## 2. Event-Driven Architecture Design

### 2.1 Architecture Overview

Command handlers ingest purchase, inventory, and loyalty signals through Azure Service Bus, persisting enriched
feature vectors and queuing outbox records in the same PostgreSQL transaction. A dispatcher publishes
`Recommendation.Model.ProfileUpdated`, `Recommendation.Suggestion.Generated`, and
`Recommendation.Model.InferenceLogged` events for analytics, Notification, and Support services. LangChain4j
pipelines pull context from vector stores and caches, ensuring that inference output respects the latest stock and
campaign states. Retries with jitter and circuit breakers prevent feedback storms when upstream feeds or LLM
endpoints degrade.

```mermaid
graph TD
  subgraph Event Ingestion
    ESB[Azure Service Bus<br/>domain topics] -->|Order.Order.Created| Ingest[Profile Ingestion Handler]
    ESB -->|Inventory.Stock.Adjusted| Ingest
    ESB -->|Loyalty.Points.Accrued| Ingest
    ESB -->|Campaign.Coupon.Issued| Ingest
  end
  Ingest -->|Persist profile & outbox| PG[(PostgreSQL aiadv)]
  PG --> Dispatcher[Outbox Dispatcher]
  Dispatcher -->|Recommendation.* events| ESBOutbound[Azure Service Bus<br/>Recommendation topic]
  PG --> Redis[Redis Projection Cache]
  Redis --> Chains[LangChain4j Pipelines]
  subgraph Inference
    Chains -->|Hybrid search| VectorStore[Azure OpenAI Vector Store]
    Chains --> GPT[Azure OpenAI GPT-4o-mini]
    Chains --> Weather[Snow/Weather API]
  end
  Chains --> SuggestionAPI[REST Recommendation APIs]
  SuggestionAPI --> Consumers[Storefront & Staff BFF]
```

### 2.2 Data Ownership & Segregation Design

| Service | Data Ownership | Responsibility Scope | Stored Data |
| --- | --- | --- | --- |
| AI Advise Service | Proprietary recommendation features & inference ledger | Embeddings, advisory history, user preference feedback, prompt templates | `feature_profile`, `behavior_event`, `recommendation_result`, `feedback_message`, `outbox_message` |
| Inventory Management Service | Inventory quantities & reservations | Source-of-truth availability, safety stock | `inventory_item`, `stock_reservation` |
| Sales Management Service | Order lifecycle | Purchase history influencing recommendation signals | `order`, `order_item`, `shipment` |
| Point Service | Loyalty ledger | Tier & balance data consumed for personalization | `point_ledger`, `tier_history` |
| Coupon Service | Campaign rules | Eligibility modifiers & promotion context | `campaign`, `coupon_rule` |

### 2.3 Event Design

#### 2.3.1 Consumed Events (Incoming Events)

| Event Name | Source | Payload Summary | Processing Logic |
| --- | --- | --- | --- |
| `Order.Order.Created` | Sales Management | Order ULID, line items, customer hash, order channel, reservation references | Update purchase vectors, boost complementary accessory embeddings, schedule post-purchase follow-up |
| `Inventory.Stock.Adjusted` | Inventory Management | SKU, warehouse, available qty, safety stock indicator | Downrank unavailable SKUs, flag backorder warnings in prompt context |
| `Loyalty.Points.Accrued` | Point Service | Customer hash, tier, accrual reason, balance delta | Adjust tier-based recommendation weights, trigger celebratory messaging if milestone reached |
| `Campaign.Coupon.Issued` | Coupon Service | Campaign id, coupon type, target segment, validity window | Enrich prompt context with active incentives, ensure suggestions respect combinability rules |
| `Cart.Cart.CheckedOut` | Payment Cart | Cart summary, applied coupons, deferred payment status | Capture checkout intents for ab-test personalization and guide upsell follow-up flows |
| `Notification.Message.Delivered` | Notification Service | Message id, template code, delivery result | Feed reinforcement learning signals about content effectiveness, measure engagement |

#### 2.3.2 Published Events (Outgoing Events)

| Event Name | Destination | Payload Summary | Emission Timing |
| --- | --- | --- | --- |
| `Recommendation.Model.ProfileUpdated` | Analytics, Support, User Management | Customer hash, profile version, significant feature deltas | After profile enrichment job persists new embeddings |
| `Recommendation.Suggestion.Generated` | Notification, Payment Cart, Sales | Recommendation id, recommended SKUs, reason codes, confidence, applicable campaign ids | Immediately after synchronous API call completes |
| `Recommendation.Model.InferenceLogged` | Analytics, Logging & Audit | Inference id, chain latency, LLM token usage, feature flags applied, outcome status | After inference telemetry written to ledger |
| `Recommendation.Feedback.Received` | Analytics, Product Management | Feedback id, source channel, sentiment score, follow-up required flag | Upon feedback persistence and classification |

## 3. Overall Architecture Design

### 3.1 Layered Architecture

The service adopts hexagonal layering to isolate domain intelligence from interfaces. Incoming REST or event adapters
normalize requests into application commands, which orchestrate domain services responsible for selecting prompts,
querying vector stores, and invoking LangChain4j chains. Persistence adapters manage PostgreSQL and vector store
interactions, while outbound ports encapsulate Service Bus publishing and external weather or model APIs.
Observability and security cross-cutting concerns reside in the platform starter, yielding consistent tracing,
metrics, and policy enforcement across layers.

```mermaid
graph TD
  UI[REST Controllers / Event Listeners] --> APP[Application Services]
  APP --> DOMAIN[Domain Services & Aggregates]
  DOMAIN -->|Ports| ADAPTERS[Persistence, Vector Store, External API Adapters]
  ADAPTERS --> INFRA[PostgreSQL / Redis / Azure OpenAI / Weather API]
  APP --> OUTBOX[Outbox Publisher]
  OUTBOX --> BUS[Azure Service Bus]
  PLATFORM[Resilience, Telemetry, Security] -.-> UI
  PLATFORM -.-> APP
  PLATFORM -.-> DOMAIN
```

### 3.2 Inter-Component Interaction

Inference pipelines coordinate multiple components: application services pull profile projections from Redis, call
domain services to compose prompt context, and delegate to LangChain4j chains that orchestrate hybrid search across
Azure OpenAI Vector Store and Cognitive Search. The chain may invoke weather fetch tools or campaign rule resolvers
before returning curated recommendations. Results are cached, persisted, and published via the outbox. Feedback
ingestion follows a similar route, classifying sentiment through LangChain4j evaluators and updating the profile
store. Circuit breakers guard each external call tier to prevent cascading slowdowns.

```mermaid
graph TD
  Client -->|GET /recommendations| RestCtrl
  RestCtrl --> RecApp[RecommendationApplicationService]
  RecApp --> Cache[Redis Projection]
  RecApp --> DomainSvc[RecommendationEngine]
  DomainSvc --> Chain[LangChain4j Chain]
  Chain --> Vector[Azure OpenAI Vector Store]
  Chain --> Search[Azure Cognitive Search]
  Chain --> WeatherTool[Weather Tool Adapter]
  Chain --> GPT
  DomainSvc --> Repo[RecommendationResultRepository]
  Repo --> Outbox
  Outbox -->|Recommendation.*| ServiceBus
  RecApp --> ProjectionUpdate[Projection Refresher]
```

## 4. UML Diagram Design

### 4.1 Class Diagrams

#### 4.1.1 Entity Classes

Feature entities encapsulate normalized behavioral signals, embeddings, and advisory results. `RecommendationProfile`
models per-customer feature vectors leveraging immutable value objects for embeddings and tier-specific weights.
`BehaviorEvent` captures time-series interactions that feed retraining. `RecommendationResult` persists inference
outputs with provenance, campaigns applied, and success metrics. Entities expose domain behaviors for merging updates
while guarding invariants such as maximum embedding drift thresholds.

```mermaid
classDiagram
  class RecommendationProfile {
    +ULID id
    +ULID customerIdHash
    +Map<String,Double> preferenceWeights
    +EmbeddingVector latestVector
    +TierSnapshot tier
    +updateFromOrder(orderData)
    +applyFeedback(feedback)
    +requireDriftWithinThreshold(newVector)
  }
  class BehaviorEvent {
    +ULID id
    +ULID profileId
    +EventType type
    +Instant occurredAt
    +Map<String,String> attributes
  }
  class RecommendationResult {
    +ULID id
    +ULID profileId
    +List<String> recommendedSkuIds
    +List<String> justificationCodes
    +double confidence
    +boolean campaignApplied
    +Instant generatedAt
  }
  RecommendationProfile "1" -- "*" BehaviorEvent : captures
  RecommendationProfile "1" -- "*" RecommendationResult : produces
```

#### 4.1.2 Service Classes

Domain services encapsulate core recommendation logic. `RecommendationEngine` orchestrates prompt assembly, vector
retrieval, and LangChain4j chain execution. `SizingAdvisorService` calculates size guidance using biomechanics
heuristics and available telemetry. `ResortInsightService` consumes weather APIs, caching resort conditions for
prompts. Services expose explicit ports for persistence, vector store, and external integrations to support testing
and future refactoring.

```mermaid
classDiagram
  class RecommendationEngine {
    -VectorStorePort vectorStore
    -InferenceClient llmClient
    -InventoryPort inventoryPort
    -CampaignPort campaignPort
    +generateSuggestions(profile, context): RecommendationResult
    +logInference(result, metrics)
  }
  class SizingAdvisorService {
    -SizingRuleRepository rules
    +advise(profile, skuAttributes): SizingAdvice
  }
  class ResortInsightService {
    -WeatherClient weatherClient
    -CachePort cache
    +getResortBrief(resortCode): ResortInsight
  }
  RecommendationEngine ..> SizingAdvisorService
  RecommendationEngine ..> ResortInsightService
```

### 4.2 Sequence Diagrams

LangChain4j driven workflows interact with multiple services to maintain cohesive experiences. The first scenario
illustrates checkout-time upsell recommendations triggered by the Payment Cart Service. The second traces feedback
ingestion from the Notification Service following a post-purchase survey.

#### 4.2.1 Interaction Sequence with Payment Cart Service

```mermaid
sequenceDiagram
  participant CartSvc as Payment Cart Service
  participant AIAPI as AI Advise REST API
  participant RecApp as RecommendationApplicationService
  participant Engine as RecommendationEngine
  participant Vector as Vector Store
  participant GPT as Azure OpenAI
  participant Inv as Inventory Service

  CartSvc->>AIAPI: POST /api/v1/recommendations/checkout
  AIAPI->>RecApp: map to RecommendCheckoutCommand
  RecApp->>Engine: generateSuggestions(command)
  Engine->>Vector: similaritySearch(profileEmbedding)
  Engine->>Inv: fetchSkuAvailability(skuIds)
  Engine->>GPT: invokeLangChainPrompt(context)
  GPT-->>Engine: recommendations + reasoning
  Engine->>RecApp: RecommendationResult
  RecApp->>AIAPI: 200 OK payload
  RecApp->>Outbox: enqueue Recommendation.Suggestion.Generated
  Outbox->>ServiceBus: publish event
```

#### 4.2.2 Interaction Sequence with Notification Service

```mermaid
sequenceDiagram
  participant Notif as Notification Service
  participant FeedAPI as Feedback API
  participant FeedbackApp as FeedbackApplicationService
  participant Classifier as FeedbackClassifier
  participant Repo as FeedbackRepository
  participant Dispatcher as Outbox Dispatcher

  Notif->>FeedAPI: POST /api/v1/recommendations/feedback
  FeedAPI->>FeedbackApp: submitFeedback(command)
  FeedbackApp->>Classifier: classifySentiment(command)
  Classifier->>LangChain4j: evaluateFeedback
  LangChain4j-->>Classifier: sentiment score, topics
  Classifier-->>FeedbackApp: FeedbackAnalysis
  FeedbackApp->>Repo: persist feedback & profile adjustments
  FeedbackApp->>Dispatcher: enqueue Recommendation.Feedback.Received
  Dispatcher->>ServiceBus: publish event
```

## 5. ER Diagram Design

The AI Advise schema maintains normalized profile, behavior, result, and feedback tables to balance analytical
richness with transactional efficiency. Embeddings are stored as byte arrays alongside metadata for vector
versioning. Foreign keys enforce referential integrity across profile-centric aggregates, while partitioned tables
retain inference history for observability.

### 5.1 Database Design

```mermaid
erDiagram
  FEATURE_PROFILE {
    ULID id PK
    ULID customer_hash
    JSONB preference_weights
    BYTEA embedding
    VARCHAR embedding_model
    VARCHAR tier
    TIMESTAMP updated_at
  }
  BEHAVIOR_EVENT {
    ULID id PK
    ULID profile_id FK
    VARCHAR type
    JSONB attributes
    TIMESTAMP occurred_at
  }
  RECOMMENDATION_RESULT {
    ULID id PK
    ULID profile_id FK
    JSONB recommendations
    JSONB reasoning_tokens
    DOUBLE confidence
    BOOLEAN campaign_applied
    TIMESTAMP generated_at
  }
  FEEDBACK_MESSAGE {
    ULID id PK
    ULID profile_id FK
    VARCHAR channel
    JSONB payload
    VARCHAR sentiment
    BOOLEAN action_required
    TIMESTAMP received_at
  }
  OUTBOX_MESSAGE {
    ULID id PK
    VARCHAR event_type
    JSONB payload
    TIMESTAMP created_at
    VARCHAR status
  }
  FEATURE_PROFILE ||--o{ BEHAVIOR_EVENT : captures
  FEATURE_PROFILE ||--o{ RECOMMENDATION_RESULT : produces
  FEATURE_PROFILE ||--o{ FEEDBACK_MESSAGE : receives
```

### 5.2 Database Constraints & Index Design

| Table | Constraint / Index | Purpose |
| --- | --- | --- |
| `feature_profile` | `UNIQUE (customer_hash)` | Ensure one active profile per user hash |
| `feature_profile` | `GIN (preference_weights jsonb_path_ops)` | Accelerate ad-hoc behavioral analytics |
| `behavior_event` | `INDEX (profile_id, occurred_at DESC)` | Optimize recent behavior retrieval during prompt assembly |
| `recommendation_result` | `PARTITION BY RANGE (generated_at)` | Support retention policies and archival exports |
| `feedback_message` | `INDEX (profile_id, sentiment)` | Speed up negative feedback triage workflows |
| `outbox_message` | `INDEX (status, created_at)` | Support dispatcher polling efficiency |

## 6. RESTful API Endpoint Design

### 6.1 Recommendation API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/recommendations/checkout` | Generate checkout-time upsell recommendations aligned with cart context | Body: `CheckoutRecommendRequest` (cartId, skuIds, channel, locale, featureFlags); Headers: `Authorization`, `Idempotency-Key` | `RecommendationResponse` containing ranked SKUs, justifications, confidence, campaign hints |
| GET | `/api/v1/recommendations/profiles/{customerHash}` | Retrieve profile snapshot and latest advice for a customer hash (staff tools only) | Path: `customerHash`; Query: `includeHistory` flag | `RecommendationProfileView` with embeddings metadata, recent results, tier modifiers |
| POST | `/api/v1/recommendations/conversation` | Initiate conversational AI concierge session using LangChain4j tools | Body: `ConversationTurn` (messages[], contextHints); Headers: `Authorization`, `X-Session-Id` | Streaming SSE or chunked JSON containing assistant replies, suggested actions |

### 6.2 Feedback & Telemetry API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/recommendations/feedback` | Submit user or staff feedback about a recommendation outcome | Body: `FeedbackRequest` (recommendationId, sentiment, comments, channel); Headers: `Authorization` | `FeedbackAcknowledgement` with processing status, follow-up token |
| GET | `/api/v1/recommendations/metrics` | Retrieve aggregated model telemetry for operations dashboard (admin scope) | Query: `rangeStart`, `rangeEnd`, `metric[]`; Headers: `Authorization` | `RecommendationMetricsResponse` (latency percentiles, success rate, token usage) |
| POST | `/api/v1/recommendations/profile-retrain` | Trigger targeted profile retraining for staff escalations | Body: `RetrainCommand` (customerHash, reason, overrides); Headers: `Authorization`, `Idempotency-Key` | `RetrainReceipt` containing job id, estimated completion |

### 6.3 Model Governance API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/recommendations/models` | List deployed prompt and chain versions with rollout status | Query: `includeDrafts`; Headers: `Authorization` | `ModelVersionList` containing version metadata, feature flags, rollout percentages |
| PATCH | `/api/v1/recommendations/models/{chainId}` | Update rollout configuration for a given chain version | Path: `chainId`; Body: `RolloutPatch` (rolloutPercentage, flagName, monitoringPlan); Headers: `Authorization`, `If-Match` | `ModelVersionView` with updated rollout plan |
| POST | `/api/v1/recommendations/models/validate` | Execute dry-run validation of a prompt/chain against synthetic scenarios | Body: `ValidationCommand` (promptTemplateId, scenarios[]); Headers: `Authorization` | `ValidationResult` listing scenario scores, guardrail breaches |

## 7. Implementation Class Design

### 7.1 REST Resource Classes

#### 7.1.1 RecommendationResource

Handles synchronous recommendation requests, orchestrating cache lookups, application service calls, and response
shaping. It validates idempotency headers, ensures authorization scopes align with customer or staff roles, and emits
audit logs with hashed identifiers. Error handling converts LangChain4j or vector store failures into RFC7807
responses while preserving trace IDs.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `checkoutRecommendations(request, idempotencyKey)` | Generate checkout upsell suggestions | `CheckoutRecommendRequest`, `String idempotencyKey` | `RecommendationResponse` | Validate request, hydrate context from Redis, call `RecommendationApplicationService`, publish metrics |
| `getProfile(customerHash, includeHistory)` | Retrieve profile snapshot | `String customerHash`, `boolean includeHistory` | `RecommendationProfileView` | Authorize staff scope, query projections, redact sensitive metadata |
| `conversation(turn, sessionId)` | Manage conversational concierge turn | `ConversationTurn`, `String sessionId` | `Flux<ConversationChunk>` | Route to LangChain4j streaming chain, enforce rate limits, push telemetry |

#### 7.1.2 FeedbackResource

Collects qualitative feedback and retraining commands while enforcing throttling policies. The resource pushes
commands into application services and orchestrates asynchronous responses using ULID correlation IDs for follow-up
tracking.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `submitFeedback(request)` | Ingest end-user or staff feedback | `FeedbackRequest` | `FeedbackAcknowledgement` | Persist feedback, classify sentiment, enqueue outbox event |
| `getMetrics(rangeStart, rangeEnd, metric)` | Fetch aggregated telemetry | `Instant rangeStart`, `Instant rangeEnd`, `List<String> metric` | `RecommendationMetricsResponse` | Authorize admin role, query analytics projections, format charts |
| `scheduleRetrain(command, idempotencyKey)` | Trigger targeted profile retraining | `RetrainCommand`, `String idempotencyKey` | `RetrainReceipt` | Validate staff permissions, enqueue retraining job, emit audit event |

### 7.2 Application Service Classes

#### 7.2.1 RecommendationApplicationService

Coordinates recommendation generation by merging profile projections, external campaign context, and inventory
availability. It manages cache hydration, fallback strategies (popular products when LLM unavailable), and writes
inference results plus outbox records transactionally.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `generateCheckoutAdvice(command)` | Produce checkout upsell guidance | `RecommendCheckoutCommand` | `RecommendationResult` | Orchestrate domain services, enforce fallback tiers, persist results |
| `streamConversation(command)` | Provide conversational concierge session | `ConversationCommand` | `Flux<ConversationChunk>` | Manage LangChain4j streaming pipeline, monitor token usage |
| `loadProfile(customerHash)` | Retrieve profile view | `String customerHash` | `RecommendationProfileView` | Aggregate projections, apply redaction, compute drift indicators |

#### 7.2.2 FeedbackApplicationService

Processes feedback submissions, runs sentiment classification, and updates profiles. It ensures retraining requests
respect concurrency policies and controls the outbox emission for telemetry events.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `submitFeedback(command)` | Persist feedback & classification | `SubmitFeedbackCommand` | `FeedbackAcknowledgement` | Store feedback, invoke classifier, update profile weights |
| `retrieveMetrics(query)` | Aggregate telemetry for dashboards | `MetricsQuery` | `RecommendationMetricsResponse` | Query read models, calculate percentiles, enforce caching |
| `scheduleRetrain(command)` | Launch targeted retraining | `RetrainCommand` | `RetrainReceipt` | Validate conditions, enqueue retrain tasks, emit audit trail |

### 7.3 Domain Service Classes

#### 7.3.1 RecommendationEngine

Central domain service orchestrating hybrid retrieval augmented generation. It enforces inventory-aware filtering,
selects prompt templates based on feature flags, and interacts with LangChain4j chain executors. The service records
inference metrics and guards against prompt injection by sanitizing inputs.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `generateSuggestions(profile, context)` | Produce ranked recommendations | `RecommendationProfile`, `RecommendationContext` | `RecommendationResult` | Retrieve vectors, query inventory, invoke chain, filter results |
| `logInference(result, metrics)` | Persist inference telemetry | `RecommendationResult`, `InferenceMetrics` | `void` | Write ledger records, enqueue outbox, publish metrics |

#### 7.3.2 FeedbackClassifier

Classifies qualitative feedback using LangChain4j evaluators and determines retraining urgency. It encapsulates prompt
templates and sentiment thresholds while supporting future replacement with specialized models.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `classify(command)` | Analyze feedback sentiment | `SubmitFeedbackCommand` | `FeedbackAnalysis` | Invoke LangChain4j evaluation chain, map to sentiment scores |
| `requiresFollowUp(analysis)` | Decide escalation | `FeedbackAnalysis` | `boolean` | Apply thresholds, escalate severe issues to Support Service |

## 8. Additional Considerations

- **Resilience & Backpressure:** LangChain4j callers employ Resilience4j timeouts (2.5s) and bulkhead isolation per channel. Circuit breakers open after 10% failure rate over 60 seconds, with cached popular product fallbacks ensuring graceful degradation.
- **Observability:** Metrics such as `recommendation.inference.latency.p95`, `recommendation.vector.search.cache_hit_ratio`, and `recommendation.feedback.negative_rate` feed Grafana dashboards. Traces capture chain steps via OpenTelemetry instrumentation.
- **Security & Compliance:** All prompts strip PII and replace user identifiers with salted hashes. Secrets (OpenAI keys, weather tokens) use managed identity access to Key Vault. Audit logs capture `actor`, `action`, and `traceId` per inference.
- **Data Governance:** Embeddings older than 180 days are re-indexed; historical inference partitions beyond 395 days stream to Synapse for analytics. Profile deletion requests trigger anonymization job to scrub embeddings, aligning with privacy regulations.
- **Feature Flags & Rollout:** New chains are introduced via `FEAT_RECO_CHAIN_<name>` flags with rollout steps 1% → 10% → 25% → 50% → 100%. Rollbacks reset flag and revert to prior chain configuration within one minute.

## 9. Observability & Telemetry

### 9.1 Golden Signals & KPIs

| Metric Name | Description | Target / Threshold | Action on Breach |
| --- | --- | --- | --- |
| `recommendation.inference.latency.p95` | End-to-end LangChain4j pipeline latency for synchronous APIs | p95 < 750 ms | Investigate §12.1, inspect trace spans, enable fallback templates |
| `recommendation.chain.error.rate` | Failed chain executions / total executions (rolling 10 min) | < 1.5 % | Trigger §12.2, review provider limits, validate guardrail prompts |
| `recommendation.vector.cache.hit_ratio` | Redis hit ratio for profile/vector projections | > 0.82 | Run §12.1 step 4 cache warmers, inspect invalidation events |
| `recommendation.outbox.backlog.count` | Outbox rows older than 2 min | < 20 rows | Execute §12.3 dispatcher recovery and Service Bus checks |
| `recommendation.feedback.negative_rate` | Negative or safety-flagged feedback per 100 responses | < 12 % | Follow §12.5 escalation, review content filters |
| `recommendation.vector.drift.score` | Average cosine drift vs last retrained baseline | < 0.25 | Invoke §12.4 reindex routine, validate feature pipelines |

Dashboards:

- **Grafana – AI Advise Operations**: Shows golden signals, token usage histograms, cache hit ratio, and LangChain4j latency heatmaps.
- **Azure Monitor Workbook – Recommendation Health**: Correlates Service Bus throughput, outbox age, DLQ depth, and feature flag rollouts.
- **OpenTelemetry Trace Explorer**: Filters by `service.name="ai-advise"` and span attribute `recommendation.flow` for deep dives during incidents.

### 9.2 Logging & Tracing Standards

- Emit single-line JSON logs `{ts, level, service="ai-advise", traceId, spanId, customerHash, chainId, promptTemplateId?, msg}`; use salted SHA-256 for `customerHash` and redact free-form content.
- Include structured fields `llmProvider`, `tokenCount`, `vectorStoreLatencyMs`, `fallbackUsed`, and `featureFlag` for every inference log.
- Sample 100 % of checkout recommendation traces, 50 % of conversational sessions, and 20 % baseline for background jobs; propagate `traceparent`, `x-correlation-id`, and `x-request-id` in REST and Service Bus publishers.
- Attach trace attributes `recommendation.stage` (`ingest`, `vector-search`, `llm-call`, `post-process`) and `recommendation.guardrail` (boolean) to simplify triage in Azure Monitor and Jaeger.

### 9.3 Alerting & Incident Signals

| Alert | Trigger | Channel | Runbook Reference |
| --- | --- | --- | --- |
| Inference Latency Spike | `recommendation.inference.latency.p95 > 750 ms` for 15 min | PagerDuty SEV2 | §12.1 |
| Chain Failure Surge | `recommendation.chain.error.rate > 0.015` for 10 min | PagerDuty SEV2 | §12.2 |
| Outbox Backlog Growth | `recommendation.outbox.backlog.count > 20` for 5 min | PagerDuty SEV2 | §12.3 |
| Vector Drift Threshold Breach | `recommendation.vector.drift.score > 0.25` for 30 min | Teams #ai-advise-ops | §12.4 |
| Negative Feedback Spike | `recommendation.feedback.negative_rate > 0.12` for 10 min | PagerDuty SEV1 | §12.5 |

Sample Kusto query – monitor LLM error rates:

```kusto
AppTraces
| where Resource == "ai-advise"
| where customDimensions["llmProvider"] == "AzureOpenAI"
| summarize failures = countif(severityLevel == 3), total = count()
          by bin(timestamp, 5m), chainId = tostring(customDimensions["chainId"])
| extend errorRate = failures * 1.0 / total
| where errorRate > 0.015
```

### 9.4 Synthetic Probes & Smoke Tests

- Hourly GitHub Actions workflow runs synthetic checkout and conversational flows using sandbox profiles to verify chain health, Redis cache warmers, and fallback logic.
- Azure Monitor availability test calls `/api/v1/recommendations/checkout` with canned payloads, requiring target body hash to match expected deterministic response.
- Weekly chaos drill injects 300 ms latency and 429 responses via Toxiproxy around Azure OpenAI, validating circuit breakers and resilience metrics.
- Pre-release validation job replays the last 1,000 anonymized production contexts in dark mode (`SAFE_RECO_DARK_LAUNCH`) and compares results against guardrail thresholds.

## 10. Security & Compliance

### 10.1 Access Control & Authentication

- REST endpoints operate as an OAuth2 resource server validating Azure Entra ID RS256 JWTs with scopes `reco.read`, `reco.write`, `reco.admin`; conversational APIs require `roles` claim `customer` or `staff` accordingly.
- Internal service consumers (Payment Cart, Frontend BFF, Support) use managed identities mapped to app roles that grant minimum required scopes (`reco.recommend`, `reco.feedback`, `reco.telemetry`).
- Administrative model governance endpoints enforce Conditional Access MFA, API Management IP allow lists, and require `Idempotency-Key` for mutating operations.

### 10.2 Data Protection Controls

- Treat embeddings, prompt templates, and behavioral events as `SENSITIVE_ORDER`; persist only salted `customer_hash` identifiers and mask free-form text in logs and events.
- Encrypt columns (`embedding`, `preference_weights`, `feedback_payload`) using PgCrypto; rotation keys stored in Azure Key Vault and accessed via managed identity.
- Redis namespaces enforce TLS 1.2+, ACLs, and 24-hour maximum TTL; purge caches on feature flag rollback or GDPR deletion to avoid stale personalization.
- Domain events include HMAC-SHA256 signatures with active key id, and payloads omit chat transcripts longer than 500 characters to limit PII exposure.

### 10.3 Threat Detection & Hardening

- Apply prompt-injection filtering using LangChain4j guardrails; block requests containing high-risk phrases and emit `Audit.Security.EventLogged` with sanitized payload fingerprints.
- Implement rate limiting (Bucket4j) on conversational sessions per IP and per access token; excessive throttling toggles `SAFE_RECO_READ_ONLY_MODE` feature flag.
- Run OWASP Dependency Check, Trivy (container), and SonarQube security gates (fail on CVSS ≥ 7) in CI; enforce Gitleaks scanning on every PR.
- Integrate anomaly detection on token usage; sudden spikes trigger automated model throttle and notify Security Engineering for review.

### 10.4 Compliance & Governance

- Retain inference ledger, prompts, and feedback history for ≥ 3 years; archive partitions older than 395 days to Azure Synapse with anonymized hashes.
- Execute quarterly access reviews for all `reco.*` scopes and managed identities; capture evidence in compliance tracker with residual risk notes.
- Maintain dual-approval workflow for prompt or chain promotion via `FEAT_RECO_CHAIN_APPROVAL`; all approvals logged with immutable hash chain.
- Provide monthly transparency report summarizing safety interventions, model changes, and guardrail effectiveness to Product & Compliance teams.

## 11. Testing & QA Strategy

| Test Layer | Tooling | Focus Areas | Risk Mitigated |
| --- | --- | --- | --- |
| Unit | JUnit 5, AssertJ, Mockito | Recommendation engine heuristics, guardrail filters, vector drift calculators | Logic regressions, safety gap |
| Component | Spring Boot Test slices (`@WebMvcTest`, `@DataJpaTest`) | REST security filters, outbox persistence, Redis cache wiring | Auth misconfig, serialization drift |
| Contract | Spring Cloud Contract, AsyncAPI schema gates | REST contracts with Payment Cart/BFF, `Recommendation.*` events | Consumer breakage, schema drift |
| Integration | Testcontainers (PostgreSQL, Redis, Service Bus, Azure OpenAI emulator) | End-to-end inference pipeline, fallback activation, outbox dispatch | Cross-service workflow failure |
| Performance | k6, Gatling, JFR profiling | Peak checkout load (1,200 req/min), conversational concurrency, token usage ceilings | Latency spikes, cost overruns |
| Chaos & Resilience | Toxiproxy, Resilience4j fault injection | Provider outage, Redis eviction storm, Service Bus throttling | Resilience gaps, cascading failures |
| Safety & Security | LangChain4j safety harness, ZAP baseline, Dependency Check | Prompt injection, XSS/CSRF on feedback endpoints, CVE exposure | Safety breach, exploited vulns |

Additional Practices:

- Nightly synthetic regression replays curated prompt scenarios to compare score deltas and guardrail decisions before releasing model changes.
- Idempotency suite replays duplicate `Recommendation.Suggestion.Generated` events to confirm downstream consumers ignore duplicates.
- Dark-launch harness mirrors 5 % of production contexts to candidate chains and records divergence metrics for experimentation sign-off.

## 12. Operational Runbooks

### 12.1 Inference Latency Degradation (SEV2)

1. Validate PagerDuty alert and review Grafana "AI Advise Latency" dashboard for `recommendation.inference.latency.p95` trend.
2. Pull representative trace samples, identify slow spans (vector search vs LLM); warm Redis caches and verify circuit breaker state.
3. Check Azure OpenAI metrics for throttling or rate limit status; if saturation observed, reduce rollout percentage via `/models/{chainId}` PATCH.
4. Enable fallback templates (`SAFE_RECO_FALLBACK_CHAIN`) and coordinate with BFF to notify business stakeholders until latency < 750 ms.

### 12.2 LLM Provider Error Surge (SEV2)

1. Confirm `recommendation.chain.error.rate` spike and inspect Kusto query output for error codes (429/500).
2. Verify LangChain4j circuit breaker status; temporarily reduce concurrency and token budget via feature flags.
3. Switch to backup deployment or regional endpoint, updating Key Vault references if failover required.
4. Notify Azure OpenAI support with correlation IDs; document incident timeline in ops log and monitor recovery over 30 min window.

### 12.3 Outbox Backlog Accumulation (SEV2)

1. Check `recommendation.outbox.backlog.count` and oldest event age; ensure dispatcher pod health probes are passing.
2. Inspect Spring Boot actuator `/health/outbox` endpoint and restart dispatcher worker if stuck (idempotent publish enforced).
3. Review Service Bus metrics for throttling; scale message throughput units or rotate managed identity credentials if auth failures present.
4. Run administrative replay `/admin/v1/recommendations/outbox/replay?fromEventId=<ulid>` and monitor backlog drain; confirm downstream consumers caught up.

### 12.4 Vector Drift Threshold Breach (SEV2)

1. Validate `recommendation.vector.drift.score` increase and identify affected segments via analytics workbook.
2. Trigger targeted retraining (`POST /profile-retrain`) for top 100 impacted profiles and monitor drift delta after completion.
3. Rebuild embeddings by re-running nightly batch with fresh feature weights; ensure vector store version bump propagated.
4. Update documentation with root cause (e.g., new campaign, data ingest lag) and schedule follow-up review with Data Science.

### 12.5 Safety Feedback Spike (SEV1)

1. Review alert showing `recommendation.feedback.negative_rate` breach and sample feedback records flagged by guardrails.
2. Activate `SAFE_RECO_READ_ONLY_MODE` to restrict conversational features to deterministic templates.
3. Engage Trust & Safety to assess content, escalate severe cases to Support Service, and notify Product owners.
4. Analyze prompt logs for injection patterns, adjust guardrail templates, and backfill audit report; keep mode in place until rate < 8 % for 1 h.
