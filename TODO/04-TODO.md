# 04-Sales-Management-Service – Spec Compliance Backlog

> Design reference: `design-docs/04-Sales-Management-Service.md`
> Implementation under review: `projects/04-sales-management-service`

The following gaps and inconsistencies were detected while comparing the service implementation against the detailed design. Items are ordered by priority so they can be triaged into GitHub issues.

1. **(Critical)** Missing ingestion of `Cart.Cart.CheckedOut` (Spec §2.3.1)  
   - The design requires an asynchronous consumer that validates idempotency and boots the saga when a cart is checked out.  
   - The code only offers a synchronous `createOrder` REST endpoint; no Service Bus listener exists.  
   → Implement an Azure Service Bus listener that validates the `Idempotency-Key`, verifies reservations, and kicks off the payment orchestration.  
   - **Fix plan:** Introduce a new `CartCheckoutEventListener` (name TBD) annotated with `@ServiceBusListener` for `Cart.Cart.CheckedOut`. Validate the key against Redis, then call `OrderSagaOrchestrator.startCheckoutSaga()`. Extend the `asyncapi` spec with the payload schema and expose a metric such as `order.checkout.event.lag` for monitoring.

2. **(Critical)** Incomplete coverage of inbound/outbound events (Spec §2.3.1 & §2.3.2)  
   - Handlers for `Inventory.Stock.Confirmed`, `Inventory.Stock.ReservationExpired`, `Inventory.Stock.Released`, `Payment.Payment.Captured`, `Payment.Payment.Failed`, `Fulfillment.ShipmentPartiallyFulfilled`, `Return.RMA.Closed`, and `FeatureFlag.Updated` are missing.  
   - Outgoing events such as `Order.Order.PaymentPending`, `Order.Order.PaymentAuthorized`, `Order.Order.InventoryAllocated`, `Order.Order.ShipmentPartiallyFulfilled`, and `Order.Order.Completed` are not emitted.  
   → Align event handling and outbox publishing with the design contract.  
   - **Fix plan:** Implement dedicated `@ServiceBusListener` handlers that translate inbound events into saga commands. On the publishing side, add a `DomainEventFactory` that builds `OutboxEvent` instances with configurable event names and schema versions, then dispatch them through `OutboxDispatcher`. Update the `asyncapi` / JSON Schemas and add event-driven tests (e.g., Spring Cloud Stream binder tests).

3. **(Critical)** Saga/state-machine orchestration missing (Spec §3.1, §3.2)  
   - The design specifies Spring Statemachine plus a Temporal adapter; current code calls `OrderService` directly without orchestration.  
   → Introduce a proper saga orchestrator with guards, compensation, and retry policies.  
   - **Fix plan:** Create `OrderSagaStateMachineConfig` defining states (`INIT`, `WAITING_FOR_PAYMENT`, `WAITING_FOR_INVENTORY`, `FULFILLING`, `COMPLETED`, `CANCELLED`) and events (`PAYMENT_AUTHORIZED`, `PAYMENT_FAILED`, `INVENTORY_CONFIRMED`, etc.). Drive the state machine from a Temporal workflow (`OrderWorkflow`) whose activities handle compensation (void payment, release inventory). Persist saga state in an `order_saga` table to enable crash recovery.

4. **(High)** Missing CQRS read model (Spec §1.2, §3.1)  
   - High-volume read projections with Redis caching are mandated, but the implementation returns JPA entities directly.  
   → Add dedicated read models, projections, and query APIs.  
   - **Fix plan:** Introduce an `OrderView` record plus an `OrderProjectionUpdater` that pushes updates to Redis (`order:view:{orderId}`) and to a read-optimized PostgreSQL table. Create an `OrderQueryController` that serves `GET /api/v1/orders/{orderId}` with Redis-first lookup and DB fallback (TTL 300 seconds).

5. **(High)** REST endpoints not aligned with spec (Spec §6)  
   - Endpoints such as `confirm-payment`, `cancel`, `split-shipment`, `/orders`, `/orders/{id}/shipments`, and `/procurement` are missing or incomplete.  
   → Implement the full Problem+JSON-compliant API surface.  
   - **Fix plan:** Update the OpenAPI definition (`openapi/order.yaml`), add `OrderCommandController` and `OrderQueryController`, and wire a `RestExceptionHandler` that returns `ProblemDetail`. Include filters that enforce `If-Match`, `ETag`, and `Idempotency-Key` headers per the design.

6. **(High)** Idempotency storage missing (Spec §4, API & Event Contract Policies)  
   - The design expects Redis-backed idempotency with a 30-minute TTL; the implementation performs a basic `cartId` check.  
   → Introduce a Redis-backed idempotency service and header validation.  
   - **Fix plan:** Add `IdempotencyService` using `RedisTemplate<String, IdempotencyRecord>` to persist request hashes under `idempotency:orders:{key}`. Insert an `IdempotencyFilter` that short-circuits duplicate calls and record a metric such as `order.idempotency.duplicate`.

7. **(High)** Messaging layer is still a stub (Spec §1.3, §2)  
   - `EventPublisher` only logs; it does not send to Service Bus, sign events, or propagate trace headers. Consumers lack `@ServiceBusListener` and DLQ handling.  
   → Replace stubs with Azure SDK-based publisher/consumer implementations.  
   - **Fix plan:** Implement `AzureServiceBusEventPublisher` backed by `ServiceBusSenderClient` targeting `domain.order.v1`. Attach `X-Event-Key-Id` plus HMAC signatures. Configure `ServiceBusProcessorClient` consumers with DLQ routing and retry/backoff via Resilience4j. Ensure `traceparent` propagation via a `PropagationComponent`.

8. **(High)** Security/RBAC enforcement absent (Spec §7, §6.1.1)  
   - No `@PreAuthorize` rules or OAuth2 scope checks (`sales.write`, `sales.admin`); PII logging is not masked.  
   → Implement Spring Security policy enforcement and logging hygiene.  
   - **Fix plan:** Extend `SecurityConfig` to merge JWT `roles` and `scp` claims into authorities (`SCOPE_sales.write`, `SCOPE_sales.admin`). Guard endpoints with `@PreAuthorize("hasAuthority('SCOPE_sales.write')")` etc., and configure the resource server with Azure Entra JWKS. Add a `StructuredLoggingInterceptor` that hashes user IDs via `HashingService.sha256WithSalt` for logs and persists `before_hash` / `after_hash` in the audit trail.

9. **(Medium)** Feature flag integration missing (Spec §1.2)  
   - Flags like `FEAT_ORDER_SPLIT_SHIP` and `SAFE_ORDER_FRAUD_CHECK` are not consulted.  
   → Wire Azure App Configuration feature flags into saga logic.  
   - **Fix plan:** Add `FeatureFlagService` that fetches flag values via the Azure SDK. Integrate flags into `OrderSagaOrchestrator`, enabling fraud checks or split shipment behavior when toggled. Handle `FeatureFlag.Updated` events to refresh the local cache.

10. **(Medium)** Outbox envelope requirements unmet (Spec §4.2)  
    - HMAC signing and `X-Event-Key-Id` headers are missing; only `Order.Order.Created` is emitted with schema version `1.0.0`.  
    → Enhance the event envelope and extend event coverage.  
    - **Fix plan:** Implement `EventEnvelopeBuilder` that populates `id`, `type`, `occurred_at`, `producer`, `schema_version`, `correlation_id`, and `trace_id`. Sign payloads via `KeyVaultSigningService`, emit the Key ID header, and bump schema versions (e.g., to `1.1.0`). Add JSON Schemas under `/docs/events/` and enforce backward compatibility via Pact tests.

11. **(Medium)** Payment/inventory compensation logic incomplete (Spec §2.3.1, §7.2)  
    - No compensation flows when `Payment.Payment.Captured`, `Payment.Payment.Failed`, or `Inventory.Stock.Released` occur.  
    → Add domain services handling compensation and metrics.  
    - **Fix plan:** Create `OrderCompensationService` that voids authorizations via `PaymentService`, releases reservations via `InventoryService`, and updates `order.compensation.executed`. On success, write double-entry records to `OrderLedger` and publish inventory events. Cover duplicate messages and timeout scenarios in tests.

12. **(Medium)** Return/RMA handling is one-sided (Spec §2.3.1)  
    - `Return.RMA.Closed` processing and `RefundInitiated` emission are absent.  
    → Implement the return saga, points reversal, and refund initiation.  
    - **Fix plan:** Add `ReturnEventListener` that launches a sub-saga invoking `RefundService` and `LoyaltyService` when `Return.RMA.Closed` arrives. Emit `Order.Order.RefundInitiated` and `Loyalty.Points.Reversed` via the outbox and track `order.return.cycle_time`.

13. **(Low)** Observability gaps (Spec §8)  
    - `correlationId` / `traceId` are hard-coded; no propagation from HTTP headers. Metrics like `order.saga.execution.latency` are not wired.  
    → Integrate trace propagation and complete the metric wiring.  
    - **Fix plan:** Implement `TracingPropagationFilter` that copies `traceparent`, `tracestate`, and `x-correlation-id` into MDC and event envelopes. Annotate saga steps with Micrometer `Timer`/`Counter` using canonical metric names and refresh Grafana dashboards and Alertmanager thresholds.

14. **(Low)** Runbook/Admin API gaps (Spec §6.4, §5.2)  
    - Admin endpoints lack the specified RBAC and audit logging.  
    → Enforce access control and emit audit events per the design.  
    - **Fix plan:** Guard admin endpoints with `@PreAuthorize("hasAuthority('SCOPE_sales.admin')")`, emit `Audit.Security.EventLogged` via `AuditLogService`, and capture IP, actor hash, and before/after hashes. Document the runbook in `/runbooks/sales-management-admin.md` and confirm that Kibana surfaces the audit trail.

---

Revalidate the service against the design once these items are closed, and update this backlog if the specification changes.
