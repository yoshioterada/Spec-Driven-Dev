# 05-Payment-Cart-Service – Spec Compliance TODO

> Design reference: `design-docs/05-Payment-Cart-Service.md`
> Implementation under review: `projects/05-payment-cart-service`

The following gaps were identified while comparing the current implementation with the detailed design specification. Items are ordered by urgency so they can be converted into GitHub issues for remediation.

1. **(Critical)** Missing Azure Service Bus consumers for required inbound events (Spec §2.3.1)  
   - The service is expected to consume `Inventory.Stock.ReservationExpired`, `Pricing.Coupon.Deactivated`, `Loyalty.Points.Accrued`, `FeatureFlag.Updated`, `User.Profile.Updated`, `Order.Order.Canceled`, etc.  
   - There are no `@ServiceBusListener` components or adapters; cart state is never updated from upstream signals.  
   → Implement resilient Service Bus processors (with DLQ + retry policies) that hydrate carts, refresh projections, and trigger compensations per event contract.  
   - **Fix Plan:** Create dedicated listener classes per event family using `ServiceBusProcessorClient` with max-delivery + DLQ routing; translate payloads into application services that update cart aggregates, revoke coupons, refresh feature flags, and release payment holds. Wire tracing headers and add contract tests validating payload handling.

2. **(Critical)** Payment and checkout saga steps are placeholders and do not integrate with external systems (Spec §1.1, §2.1, §3.2)  
   - `CheckoutService` simply generates random IDs, never calls payment gateways, loyalty, or inventory services, and does not persist saga progress beyond basic fields.  
   - Multi-tender logic in `PaymentDomainService` is unused, and payment allocation entities are never written.  
   → Wire the saga to the Payment Gateway SDK abstraction, loyalty redemption service, and inventory reservation workflow with compensating actions and retry/backoff rules.  
   - **Fix Plan:** Refactor `CheckoutService` into a Temporal-orchestrated workflow that invokes adapters for payment authorization, loyalty redemption, and inventory reservations; persist `CheckoutSaga` state transitions and allocation records; implement compensating commands (void payments, rollback points, release reservations) with Resilience4j retry/backoff policies and saga metrics.

3. **(Critical)** Outgoing `Payment.*` events and enriched `Cart.*` payloads are not published (Spec §2.3.2)  
   - Only `Cart.Cart.Created/Updated/CheckedOut` (stub) events are emitted, lacking payment status propagation (`Payment.Payment.Authorized`, `Payment.Payment.AuthorizationFailed`, etc.).  
   - Event envelopes omit schema versioning, reservation details, and tender breakdowns required downstream.  
   → Extend the outbox writer to publish the full suite of `Cart.*` and `Payment.*` events with contract-compliant payloads.  
   - **Fix Plan:** Extend the domain event factory to emit all specified event types with complete payloads (totals, tender allocations, reservation IDs, trace metadata) and schema versioning; add JSON Schema files under `docs/events`, update `OutboxEvent` creation to include schema version and signatures, and implement contract tests ensuring payload compatibility.

4. **(High)** Idempotency is not enforced even though headers are accepted (Spec §1.2)  
   - Controller methods read `Idempotency-Key`, but there is no persistence or Redis cache to prevent duplicate execution; `IdempotencyKeyRepository` is unused.  
   → Introduce an idempotency service backed by Redis (30‑minute TTL) that hashes request payloads and replays saved responses.  
   - **Fix Plan:** Implement `IdempotencyService` storing request fingerprint and response body in Redis (`idempotency:cart:{key}`) with 30‑minute TTL; add servlet filter/aspect that short-circuits duplicate calls and writes audit metrics; backfill cleanup job leveraging `IdempotencyKeyRepository` for fallback persistence.

5. **(High)** CQRS projections and Redis-backed read models are absent (Spec §1.2, §3.1)  
   - Read calls (`getCart`, `listCarts`) query JPA entities directly and live inside the command controller.  
   - Redis configuration exists but is not used for projections.  
   → Build projection updaters, Redis caches (`cart:view:{cartId}`), and dedicated query controllers with cache-first retrieval semantics.  
   - **Fix Plan:** Introduce projection handlers that listen to cart domain events and populate Redis + read-side tables; split controllers into `CartCommandController` and `CartQueryController`, implementing cache-first retrieval with fallback to Postgres and adding cache invalidation on mutations.

6. **(High)** Azure App Configuration feature flags are not integrated (Spec §1.2)  
   - No code references `FEAT_CART_MULTI_TENDER`, `SAFE_CART_FRAUD_SCORE_CHECKOUT`, or other flags.  
   → Add a feature flag service to gate multi-tender flows, fraud scoring, chaos toggles, and progressive rollout logic per specification.  
   - **Fix Plan:** Implement `FeatureFlagService` backed by Azure App Configuration SDK with caching and refresh hooks; guard multi-tender branches, fraud checks, and chaos toggles via feature evaluations and subscribe to `FeatureFlag.Updated` events to refresh local state.

7. **(High)** REST API surface is incomplete compared with the contract (Spec §6)  
   - Endpoints for coupon application/removal, payment allocation management, totals retrieval, audit export, payment capture/void, and admin operations are missing.  
   → Implement the documented endpoints with Problem+JSON error handling, pagination, ETag/`If-Match`, and RBAC guards.  
   - **Fix Plan:** Update OpenAPI spec then implement missing controllers (`CartCouponController`, `CartPaymentController`, `CartAdminController`, etc.) with validation, pagination support, and `ProblemDetail` exception handler; enforce optimistic concurrency via ETags and add integration tests matching spec scenarios.

8. **(High)** Messaging layer still uses a stub publisher (Spec §1.3)  
   - `StubEventPublisher` only logs events and randomly fails; no Azure Service Bus sender, HMAC signing, or trace propagation exists.  
   → Replace with a production-ready publisher that signs payloads, attaches `X-Event-Key-Id`, and honors retry/bulkhead policies.  
   - **Fix Plan:** Implement `AzureServiceBusEventPublisher` using `ServiceBusSenderClient`, incorporate HMAC signing via Key Vault-managed keys, propagate tracing headers, and configure Resilience4j circuit breakers/bulkheads; remove stub and add publisher health indicators.

9. **(Medium)** Security and PCI controls are missing (Spec §1.2)  
   - There is no `@PreAuthorize` scope enforcement, and logs print raw payment tokens (`PaymentDomainService`).  
   - Payment allocation records persist tokens without vault references or encryption.  
   → Integrate Spring Security with OAuth2 scopes (`cart.write`, `cart.admin`), mask sensitive data in logs, and persist only vaulted token references per PCI guidance.  
   - **Fix Plan:** Configure Spring Security resource server with Entra JWKS, add method-level `@PreAuthorize` annotations, implement logging interceptors that hash PII/payment data, and store only token references from the payment vault while ensuring encryption-at-rest for sensitive columns.

10. **(Medium)** Observability and tracing gaps (Spec §1.2)

    - Correlation/trace IDs are null in outbox events, and OTel context is not propagated across HTTP or messaging boundaries.
    - → Add web filters/interceptors to capture `traceparent`/`x-correlation-id`, enrich events, and emit Micrometer timers for checkout, payment auth, and reservation steps.
    - **Fix Plan:** Introduce servlet filter and messaging interceptor to capture/propagate tracing headers, update `OutboxEvent` creation to include correlation/trace IDs, and instrument critical paths with `@Timed` metrics plus exemplars in Grafana dashboards.

11. **(Medium)** Outbox envelope lacks contract fields and validation (Spec §2.1)

    - Events omit producer identifiers, schema versions, signature headers, and integrity checks mandated by the platform.
    - → Introduce an envelope builder that enforces the common event contract and add consumer-driven schema tests.
    - **Fix Plan:** Build an `EventEnvelopeBuilder` that stamps producer ID, schema version, ULID event ID, occurred_at, correlation/trace IDs, and HMAC signature; validate envelopes in unit tests and ensure backward-compat schema checks run in CI.

12. **(Low)** Scheduled jobs use inefficient full-table scans and emit non-spec events (Spec §5.1)

    - `AbandonedCartDetectionService` loads every cart instead of querying by status/updated_at, and emits `Cart.Cart.RecoveryEmailRequested`, which is not defined in the spec.
    - → Optimize queries with proper repository methods and align emitted events with the documented catalog.
    - **Fix Plan:** Add repository queries filtering by status and timestamp with pagination, refactor scheduler to batch process, and replace non-spec events with `Cart.Cart.Abandoned`/`Cart.Cart.AbandonmentReminder` payloads that match the design; cover with scheduler integration tests.

---

Reassess the implementation against the specification after these items are addressed, and update this backlog as the design evolves.
