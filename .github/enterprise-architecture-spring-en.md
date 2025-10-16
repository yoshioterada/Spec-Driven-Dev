# Enterprise Java Application Architecture (Spring Boot / Java 21 Edition)

## Table of Contents

1. [Overview](#overview)
2. [Functional Requirements](#functional-requirements)
3. [Non-Functional Requirements](#non-functional-requirements)
4. [Domain-Driven Design (DDD)](#domain-driven-design-ddd)
5. [Modern Development Process](#modern-development-process)
6. [Enterprise Architecture Patterns](#enterprise-architecture-patterns)
7. [Technology Stack Selection](#technology-stack-selection)
8. [Quality Assurance](#quality-assurance)
9. [Operations & Maintenance](#operations--maintenance)
10. [Conclusion](#conclusion)

---

## Overview

This document provides a systematic guide for designing and implementing enterprise-grade business systems using **Spring Boot 3.5+ and Java 21 LTS**. It refactors and optimizes the principles originally described for a Jakarta EE 11 based system into the Spring ecosystem, emphasizing cloud-native practices, modularity, security, observability, and continuous delivery with production resilience.

We actively leverage Java 21 features—Virtual Threads (Project Loom), Records, Pattern Matching, and Structured Concurrency (Incubator)—to improve thread efficiency, reduce I/O blocking cost, and simplify code semantics. The framework layer embraces Spring Boot auto-configuration plus AOT / Native Image (GraalVM) analysis for reduced startup time and memory footprint. We balance vendor neutrality while allowing deep integration with managed cloud services (e.g., Azure) using abstraction boundaries to avoid lock‑in.

Priority Order: Security > Data Integrity > Availability > Performance > Feature Velocity

---

## Functional Requirements

### 1. Business Capabilities

- Core Domain Logic: Aggregates, invariants, explicit bounded contexts
- UI / Frontend Integration:
  - RESTful API (Spring MVC / WebFlux)
  - GraphQL (spring-graphql)
  - WebSocket / STOMP (Spring Messaging)
  - Server-Sent Events / reactive streams outputs
  - SPA / PWA integration: Next.js + React / TypeScript (SSR / ISR)
  - HATEOAS & OpenAPI auto-documentation
- Data Management:
  - CRUD (Spring Data JPA / JDBC / optional MyBatis)
  - Advanced search (Elasticsearch / OpenSearch / RDB + Pageable + Specification)
  - Reporting & aggregation (QueryDSL / jOOQ / BI export)
  - Batch workloads (Spring Batch) with parallel steps + Virtual Threads
  - ETL / CDC (Debezium + Kafka Connect)
  - Streaming pipelines (Spring Cloud Stream / Kafka Streams / Flink integration)

### 2. System Integration

- External Integrations:
  - REST clients (WebClient / RestTemplate migration strategy)
  - gRPC (grpc-spring-boot-starter)
  - SOAP (Spring Web Services) – phased legacy replacement
  - EDI / B2B (AS2 gateway / SFTP / MQ)
  - External identity (OpenID Connect / SAML via Spring Security SAML2)
- Internal Integrations:
  - Event-driven (Kafka / RabbitMQ / Azure Service Bus)
  - Asynchronous messaging (Spring Cloud Stream binders)
  - Saga (choreography / orchestration using Temporal.io / Camunda / Spring Statemachine)
  - Distributed caching (Redis / Hazelcast)
  - Centralized configuration (Spring Cloud Config / Vault)

---

## Non-Functional Requirements

### 1. Performance

- API p95 latency: < 1s (target p50 < 200ms)
- Batch SLA: completes within maintenance window (parallel + idempotent retries)
- DB query average: < 80ms (indexes / caching / CQRS strategy)
- High concurrency: Virtual Threads + non-blocking I/O evaluation (WebFlux vs MVC)
- Throughput: 1,000–5,000 TPS scalable (horizontal scale + cache layering)

### 2. Availability & Reliability

- Uptime: ≥ 99.9% (multi-AZ, rolling deployments)
- RTO 4h / RPO 1h (PITR + audit event journal)
- Fault isolation: Bulkhead via dedicated pools (Resilience4j)
- Graceful degradation: cache / last-known-state fallbacks on dependency impairment

### 3. Security

- Spring Security 6.x + OIDC / OAuth2 / JWT RS256
- RBAC + future ABAC (policy provider / attribute resolver)
- MFA / WebAuthn (FIDO2) options
- TLS 1.3 / mTLS (Service Mesh: Istio / Linkerd)
- Data encryption: KMS, TDE, field-level (transparent adapter)
- Signed audit events (traceId, correlationId, actor, beforeHash, afterHash)
- Threat controls: OWASP Top 10, CSRF tokens, CSP, input validation, rate limiting (Bucket4j / API Gateway)

### 4. Scalability & Maintainability

- Modular architecture: multi-module Gradle/Maven (domain, app, infra, interfaces)
- Hexagonal + DDD tactical layering
- Config-as-Code / GitOps (FluxCD / ArgoCD)
- Replaceable adapters (DB / broker / cache) via ports

---

## Domain-Driven Design (DDD)

### 1. Strategic Design

- Bounded Context definition & context maps (upstream/downstream: Conformist / ACL)
- Ubiquitous language captured in ADRs & glossary repository
- Domain event naming: `<Context>.<Aggregate>.<PastTense>` (e.g., `Order.Order.Created`)

### 2. Tactical Design

- Entities: JPA, value immutability via Records
- Value Objects: Java Records + validation (Jakarta Validation / Hibernate Validator)
- Aggregate roots: single consistency boundaries; external references by ID only
- Domain services: stateless `@Service`
- Application services: use case coordination + transaction demarcation (`@Transactional`)
- CQRS: read projections (Elasticsearch / read-optimized store)
- Domain events: Outbox table → async dispatcher (Debezium or polling publisher)
- Virtual Threads: reduce thread footprint for I/O heavy workflows

### 3. Event-Driven Architecture

- Buses: Kafka (business events), RabbitMQ (low-latency commands), Service Bus (cloud integration)
- Outbox Pattern: atomic write + async publish (retries & idempotency key)
- Saga: Orchestration (workflow engine) or choreography (event cascade)
- Selective Event Sourcing: only for audit / financial ledger style domains (snapshot + compaction)

---

## Modern Development Process

### 1. Agile & DevOps

- Sprint planning / Kanban visualization (Jira / Azure Boards)
- Definition of Ready / Definition of Done clarity
- Feature flag life cycle (Unleash / LaunchDarkly / Spring Cloud feature toggles)

### 2. CI/CD Pipeline

- Build: Maven / Gradle (Java 21, tests enabled), optional AOT / Native Image
- Static analysis: SpotBugs, Checkstyle, PMD, SonarQube
- Security: OWASP Dependency Check, Snyk, Trivy (containers), Grype
- Containers: Buildpacks (Paketo) or curated Dockerfiles (distroless/minimal)
- SBOM: Syft / CycloneDX generation & signing
- Test stages: Unit → Component → Contract (Spring Cloud Contract / Pact) → Integration (Testcontainers) → E2E (Playwright / Selenium)
- Progressive delivery: Canary + Blue/Green (Argo Rollouts / Istio)
- Automated rollback: latency p95, error_rate, DLQ growth threshold triggers

### 3. Test Strategy

- Pyramid: Unit 65–75%, Service/Component 15–20%, E2E 5–10%
- Testcontainers: PostgreSQL / Kafka / Redis / LocalStack (S3 / queue emulation)
- Contract & schema gates: OpenAPI diff, AsyncAPI diff, JSON Schema backward compatibility
- Concurrency / idempotency tests: duplicate POST, optimistic lock collision, Outbox replay

---

## Enterprise Architecture Patterns

### 1. Styles

- Layered + Hexagonal (ports & adapters)
- Microservices (domain-aligned) or modular monolith → incremental extraction
- Boundary evaluation: change reason independence + data ownership + throughput/availability needs

### 2. Integration Patterns

- Synchronous: REST (OpenAPI), gRPC, GraphQL federation
- Asynchronous: Kafka topics (events), RabbitMQ exchanges (commands), DLQ, exponential backoff
- API Gateway: rate limit, authn/z, observability headers
- BFF: mobile / SPA optimized aggregation

### 3. Data Architecture

- DB per service, shared-nothing
- Referential integrity: eventual consistency via events + idempotency
- Storage selection:
  - RDBMS: PostgreSQL primary, MySQL for specific compatibility
  - NoSQL: DynamoDB / MongoDB (flexible schema), Redis (high-speed KV)
  - Search: OpenSearch / Elasticsearch
  - Analytics: Snowflake / BigQuery / Synapse via ETL
  - Time-series: TimescaleDB / InfluxDB
- Caching: read-through (stable data), write-behind (selected aggregations), TTL + event-driven invalidation
- Patterns: CQRS / Outbox / selective Event Sourcing / Saga / exponential backoff retries

---

## Technology Stack Selection

### 1. Core Runtime / Framework

- Spring Boot 3.5+ (AOT, Native Image)
- Spring Framework 6.x (virtual thread readiness / observability API)
- Spring Data (JPA, JDBC, Redis, MongoDB, Elasticsearch)
- Spring Web MVC / WebFlux (CPU-bound vs I/O-heavy criteria)
- Spring Security 6.x
- Spring Batch 5.x
- Spring Integration / Spring Cloud Stream
- Spring GraphQL, RSocket (bidirectional reactive cases)

### 2. Microservices & Cloud

- Spring Cloud 2024.x: Config, Gateway, LoadBalancer, OpenFeign, Resilience4j, Sleuth (OTel bridge)
- Service discovery: Kubernetes DNS / Consul / Eureka (legacy)
- API documentation: springdoc-openapi
- Feature flags: Unleash / FF4J
- Secret management: HashiCorp Vault / cloud key vaults
- Service mesh: Istio / Linkerd (mTLS, traffic splitting, telemetry)

### 3. Data & Messaging

- Databases: PostgreSQL / MySQL / MariaDB / Oracle (as needed) / SQL Server
- Schema migration: Flyway / Liquibase
- ORM: Hibernate 6.x (JPA 3.2) + 2nd-level cache (Redis / Caffeine)
- Messaging: Apache Kafka / RabbitMQ / Azure Service Bus
- Streaming: Kafka Streams / Flink / Spring Cloud Data Flow
- Caching: Redis / Hazelcast / Caffeine (local)

### 4. Observability

- Metrics: Micrometer + Prometheus / OpenTelemetry metrics pipeline
- Tracing: OpenTelemetry Collector → Jaeger / Tempo / Zipkin
- Logging: structured JSON (Logback + logstash encoder), correlation (traceId, spanId, userHash)
- Continuous profiling: eBPF based (Pyroscope / Parca)
- Dashboards: Grafana / Kibana / OpenSearch Dashboards

### 5. Security & Governance

- AuthN/Z: Spring Security OAuth2 Resource Server / Authorization Server (Keycloak / Auth0 / Entra ID)
- Tokens: JWT (RS256), OPA / Cedar (future ABAC policies)
- Supply chain integrity: SBOM, signed images (cosign), Sigstore (Fulcio / Rekor)
- Secret rotation: Vault dynamic secrets / short-lived credentials
- Audit: append-only table + event bus (immutable hash chain)

### 6. Developer Productivity

- Build: Gradle (configuration cache) or Maven (BOM discipline)
- Hot reload: Spring DevTools / Testcontainers reusable mode
- Code quality: Sonar, Error Prone, null-safety checks (SpotBugs + Checker Framework)

---

## Quality Assurance

### 1. Code Quality

- Static analysis: SonarQube / SpotBugs / Checkstyle / PMD
- Dependency vulnerability scanning: OWASP Dependency Check / Snyk / osv-scanner
- License validation: OSS Review Toolkit / Licensee

### 2. Testing

- Unit: JUnit 5 + Mockito / AssertJ
- Component: Spring Boot Test slice annotations (`@WebMvcTest`, `@DataJpaTest`)
- Integration: Testcontainers (DB, Kafka, Redis)
- Contract: Spring Cloud Contract / Pact
- API: REST Assured / GraphQL Tester
- E2E: Playwright / Cypress
- Chaos: Chaos Mesh / Litmus / Toxiproxy (network impairment simulation)

### 3. Performance

- Load: k6 / Gatling / JMeter
- Profiling: JFR / Async Profiler / eBPF tools
- Bottleneck analysis: flame graphs + DB query plan inspection (EXPLAIN)
- Cache efficiency: hit ratio / eviction patterns / warm-up strategy

---

## Operations & Maintenance

### 1. Monitoring & Alerting

- Golden signals: latency / traffic / errors / saturation
- Business metrics: `order.checkout.latency.p95`, `payment.authorization.failure_rate`, `inventory.reservation.lag.p95`
- Observability headers: `traceparent`, `x-correlation-id` injection
- Alert thresholds: error_rate >1%, p95 >1.2s, DLQ >50 messages

### 2. Incident Response

- Severity: SEV1 (checkout outage), SEV2 (inventory lag), SEV3 (notification delay)
- Runbooks: impact scope / recent deploy / rollback plan / workaround
- Postmortems: timeline / root cause / preventive SMART actions

### 3. Capacity & Performance Optimization

- Auto scaling: HPA (CPU / latency), KEDA (queue length), Vertical Pod Autoscaler review
- JVM tuning: G1GC / ZGC evaluation, heap / metaspace / thread stack sizing
- Virtual Threads benchmarks: compare legacy platform threads (metrics: thread count, context switches)
- Connection Pool: HikariCP sizing (maxPoolSize, timeouts, leak detection)

### 4. Security Operations

- Continuous scans: container (Trivy), IaC (tfsec / Checkov)
- Secrets: Vault transit encryption / dynamic DB credentials / lease monitoring
- Vulnerability SLA: CVSS ≥7.0 patched ≤72h (exceptions time-boxed)

---

## Conclusion

Core pillars of this Spring Boot / Java 21 architecture:

1. Domain value maximization: DDD, explicit boundaries, event-driven workflows
2. Reliability & integrity: Outbox, Saga, idempotency, auditable history
3. Observability-first: metrics, traces, structured logs, automated alerting
4. Secure-by-default: least privilege, ephemeral credentials, continuous scanning
5. Evolution path: modular monolith → evidence-based microservice extraction
6. Performance optimization: Virtual Threads, AOT, caching tiers, async pipelines
7. Supply chain assurance: SBOM, image signing, policy-as-code (OPA)

Key differences from the Jakarta EE version include: replacement of application-server centric runtime with lightweight auto-configured Spring Boot, mapping of MicroProfile capabilities to Spring (Micrometer, Spring Cloud Config, Resilience4j, OpenFeign, springdoc-openapi), and earlier formalization of Outbox, Contract Testing, Feature Flags, and supply chain security as first-class design requirements.

Future evaluation areas:

- WASM / edge runtime offloading
- Low-overhead eBPF tracing and continuous profiling
- Adoption of upcoming Java features (Valhalla / Panama)
- AI-assisted operations (anomaly detection / predictive scaling)

Following these guidelines yields a sustainable, evolvable, secure, and high-performance enterprise platform.

---

(This document is an English refactoring of the original Jakarta EE 11 guide adapted for Spring Boot / Java 21.)
