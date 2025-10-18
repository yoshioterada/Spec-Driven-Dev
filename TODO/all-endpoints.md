# REST Endpoint Inventory

## Authentication Service (`projects/01-authentication-service`)

| Method | Path | Description |
| --- | --- | --- |
| GET | /.well-known/jwks.json | Fetch the JWKS metadata from the upstream identity provider, returning Problem Details if the provider is unavailable. |
| POST | /api/v1/auth/sessions | Create a new authentication session and issue tokens, honouring optional idempotency and device fingerprint headers. |
| POST | /api/v1/auth/sessions/refresh | Exchange a refresh token for new access and refresh tokens. |
| DELETE | /api/v1/auth/sessions/{sessionId} | Revoke an existing session for the authenticated user or via admin override. |
| GET | /api/v1/auth/sessions/self | List active sessions for the caller identified by `X-Authenticated-User`. |
| POST | /api/v1/auth/sessions/introspect | Introspect a token and return RFC 7662 style token details. |
| POST | /api/v1/auth/mfa/enrol | Start MFA enrolment for the authenticated principal. |
| POST | /api/v1/auth/mfa/enrol/fido/finish | Finalise WebAuthn/FIDO enrolment for the authenticated principal. |
| POST | /api/v1/auth/mfa/verify | Verify an MFA challenge for the authenticated principal. |
| DELETE | /api/v1/auth/mfa/{methodId} | Remove or disable an MFA method, supporting admin override via header. |

## User Management Service (`projects/02-user-management-service`)

| Method | Path | Description |
| --- | --- | --- |
| POST | /api/v1/users | Create a user profile with idempotency support and return the created resource. |
| GET | /api/v1/users/{userId} | Retrieve the latest profile view for the specified user. |
| PUT | /api/v1/users/{userId} | Update a user profile using optimistic locking via the `If-Match` header. |
| DELETE | /api/v1/users/{userId} | Submit a profile deletion request which is processed asynchronously. |
| GET | /api/v1/users/{userId}/preferences | List all stored preferences for the user. |
| PUT | /api/v1/users/{userId}/preferences/{key} | Upsert a specific preference key for the user (requires `Idempotency-Key`). |
| DELETE | /api/v1/users/{userId}/preferences/{key} | Remove a stored preference for the user (requires `Idempotency-Key`). |
| POST | /api/v1/users/{userId}/roles | Grant a role to the user, returning approval metadata when required. |
| POST | /api/v1/users/{userId}/roles/{role}/approve | Approve a pending role assignment after verification (requires `Idempotency-Key`). |
| DELETE | /api/v1/users/{userId}/roles/{role} | Revoke a role from the user with idempotent semantics. |

## Inventory Management Service (`projects/03-inventory-management-service`)

| Method | Path | Description |
| --- | --- | --- |
| GET | /api/v1/inventory/availability | Search aggregated availability across warehouses and channels with pagination. |
| GET | /api/v1/inventory/replenishment-suggestions | List replenishment suggestions filtered by warehouse or status. |
| GET | /api/v1/inventory/stock-items/{sku} | Retrieve the consolidated stock summary for a SKU. |
| POST | /api/v1/inventory/stock-adjustments | Record a stock adjustment event and return its identifier. |
| PUT | /api/v1/inventory/safety-stock/{sku} | Update the safety stock threshold for a SKU in a warehouse. |
| GET | /api/v1/inventory/bundles/{bundleSku}/availability | Fetch the availability projection for a bundle SKU. |
| POST | /api/v1/inventory/bundles | Create or update a bundle definition and return its availability location. |
| DELETE | /api/v1/inventory/bundles/{bundleSku} | Deactivate an existing bundle. |
| POST | /api/v1/inventory/reservations | Create reservations for an order with request/response idempotency. |
| PATCH | /api/v1/inventory/reservations/{reservationId}/confirm | Confirm an existing reservation, optionally adjusting quantity. |
| PATCH | /api/v1/inventory/reservations/{reservationId}/release | Release some or all of a reservation back to stock. |
| GET | /api/v1/inventory/reservations/{reservationId} | Retrieve reservation details for monitoring or troubleshooting. |
| GET | /api/v1/products | Search published products with filters, pagination, and cursor support. |
| GET | /api/v1/products/{productId} | Retrieve a full product aggregate snapshot by identifier. |
| POST | /api/v1/products | Create a product draft with idempotent request replay handling. |
| PUT | /api/v1/products/{productId} | Replace a product in full, enforcing optimistic version checks. |
| PATCH | /api/v1/products/{productId} | Apply a partial update to a product aggregate. |
| DELETE | /api/v1/products/{productId} | Delete or archive a product aggregate. |
| POST | /api/v1/products/{productId}/variants | Add a variant to a product and return the updated aggregate. |
| PUT | /api/v1/products/{productId}/variants/{variantId} | Update a specific product variant. |
| DELETE | /api/v1/products/{productId}/variants/{variantId} | Remove a variant from a product. |
| POST | /api/v1/products/{productId}/images | Add a product image asset to the aggregate. |
| PUT | /api/v1/products/{productId}/images/{imageId} | Update attributes for a specific product image. |
| DELETE | /api/v1/products/{productId}/images/{imageId} | Remove a product image asset. |
| PUT | /api/v1/products/{productId}/tags | Replace the tag collection for a product. |
| PUT | /api/v1/products/{productId}/specs | Replace the additional specifications map for a product. |

*Product endpoints are exposed only when `inventory.product.module.enabled` and `feature-flags.product-crud-enabled` are both set to `true`.*

## Sales Management Service (`projects/04-sales-management-service`)

| Method | Path | Description |
| --- | --- | --- |
| POST | /api/v1/orders | Create an order with idempotency tracking and auditing. |
| GET | /api/v1/orders/{orderId} | Retrieve order details from the command-side service. |
| GET | /api/v1/orders/{orderId}/timeline | Fetch the chronological history entries for an order. |
| GET | /api/v1/orders/{orderId}/view | Retrieve the denormalised read-model view with Redis-first lookup. |
| GET | /api/v1/shipments/order/{orderId} | List shipments associated with an order. |
| POST | /api/v1/shipments/{shipmentId}/mark-shipped | Mark a shipment as shipped including carrier metadata. |
| GET | /api/v1/procurement-tasks | List pending procurement tasks for operators. |
| GET | /api/v1/procurement-tasks/order/{orderId} | Retrieve procurement tasks tied to a specific order. |
| POST | /api/v1/procurement-tasks/{taskId}/assign-vendor | Assign a vendor and expected ship date to a procurement task. |
| POST | /api/v1/procurement-tasks/{taskId}/complete | Mark a procurement task as completed. |
| GET | /api/v1/admin/outbox/failed | List outbox events that failed delivery for administrative recovery. |
| POST | /api/v1/admin/outbox/failed/{eventId}/retry | Retry dispatch of a specific failed outbox event. |
| POST | /api/v1/admin/outbox/failed/retry-all | Retry all failed outbox events in bulk. |
| GET | /api/v1/admin/outbox/status-counts | Retrieve aggregated counts of outbox event statuses. |
| DELETE | /api/v1/admin/outbox/{id} | Remove a dead-lettered outbox event after remediation. |

## Payment & Cart Service (`projects/05-payment-cart-service`)

| Method | Path | Description |
| --- | --- | --- |
| POST | /api/v1/carts | Create a cart for a channel or visitor. |
| POST | /api/v1/carts/{cartId}/items | Add an item to the cart or increase its quantity. |
| PATCH | /api/v1/carts/{cartId}/items/{itemId} | Update the quantity for a specific cart line. |
| DELETE | /api/v1/carts/{cartId}/items/{itemId} | Remove a line item from the cart. |
| POST | /api/v1/carts/{cartId}/checkout | Initiate checkout orchestration for the cart. |
| POST | /api/v1/carts/{cartId}/coupons | Apply a coupon code to the cart (requires `SCOPE_cart.write`). |
| DELETE | /api/v1/carts/{cartId}/coupons/{couponCode} | Remove a coupon from the cart (requires `SCOPE_cart.write`). |
| GET | /api/v1/carts/{cartId} | Retrieve cart details via the projection cache (requires `SCOPE_cart.read`). |
| GET | /api/v1/carts | List carts for the supplied `userId` query parameter (requires `SCOPE_cart.read`). |
| GET | /api/v1/carts/{cartId}/totals | Return calculated totals for the cart (requires `SCOPE_cart.read`). |
| GET | /api/v1/carts/{cartId}/audit | Retrieve cart audit history in the requested format (requires `SCOPE_cart.read`). |
| POST | /api/v1/carts/{cartId}/force-expire | Administratively expire a cart and invalidate projections. |
| POST | /api/v1/carts/{cartId}/resend-checkout | Re-emit the checkout event for a cart for operational recovery. |
| POST | /admin/v1/carts/rebuild-projection | Rebuild a cart projection from source data (requires `SCOPE_cart.admin`). |
| POST | /api/v1/carts/{cartId}/payments | Add a payment allocation to the cart. |
| DELETE | /api/v1/carts/{cartId}/payments/{paymentId} | Remove a payment allocation from the cart. |
| POST | /api/v1/payments/{paymentIntentId}/capture | Capture a previously authorised payment intent. |
| POST | /api/v1/payments/{paymentIntentId}/void | Void an authorised payment intent prior to capture. |
| GET | /api/v1/payments/{paymentIntentId} | Retrieve the status of a payment intent. |
| POST | /api/v1/admin/carts/{cartId}/recover | Recover an abandoned cart on behalf of a customer. |
| POST | /api/v1/admin/carts/checkout-saga/{sagaId}/restart | Restart a failed checkout saga instance. |
| POST | /api/v1/admin/carts/outbox/replay | Replay failed cart outbox events for recovery. |
| GET | /api/v1/admin/carts/abandoned/stats | Retrieve aggregated abandoned cart statistics. |
| POST | /api/v1/chaos/enable | Enable the chaos engineering simulator (dev/test profiles). |
| POST | /api/v1/chaos/disable | Disable the chaos engineering simulator. |
| POST | /api/v1/chaos/scenario/{scenario} | Select a named chaos scenario to execute. |
| GET | /api/v1/chaos/scenarios | List supported chaos scenarios. |

## Loyalty & Point Service (`projects/06-point-service`)

| Method | Path | Description |
| --- | --- | --- |
| GET | /api/v1/loyalty/customers/{customerId}/balance | Retrieve the customer’s current loyalty balance and tier. |
| GET | /api/v1/loyalty/customers/{customerId}/journal | Fetch paginated loyalty journal entries for the customer. |
| POST | /api/v1/loyalty/customers/{customerId}/accruals | Manually accrue points for a customer (staff/admin only). |
| POST | /api/v1/loyalty/customers/{customerId}/redemptions | Reserve points for redemption during checkout. |
| DELETE | /api/v1/loyalty/redemptions/{reservationId} | Cancel a redemption reservation and release points. |
| GET | /api/v1/loyalty/customers/{customerId}/tier | Retrieve tier progress and related metrics. |
| POST | /api/v1/loyalty/customers/{customerId}/tiers/evaluate | Force a tier reevaluation for a customer. |
| POST | /api/v1/loyalty/customers/{customerId}/deductions | Manually deduct points by submitting a negative accrual. |
| GET | /api/v1/loyalty/customers/{customerId}/expirations | List upcoming point expirations (placeholder implementation). |
| GET | /api/v1/loyalty/reservations/{reservationId} | Retrieve details for a specific points reservation. |
| POST | /admin/v1/loyalty/replay-outbox | Trigger replay of pending or failed loyalty outbox events. |
| POST | /admin/v1/loyalty/rebuild-projection | Rebuild loyalty balance projections, optionally for one customer. |
| POST | /admin/v1/loyalty/expiration/run | Run expiration notification or processing jobs on demand. |
| GET | /admin/v1/loyalty/health/detailed | Return detailed operational health metrics for the loyalty service. |

## Coupon Service (`projects/07-coupon-service`)

| Method | Path | Description |
| --- | --- | --- |
| POST | /api/v1/coupons | Issue a new coupon for a campaign and return the created record. |
| POST | /api/v1/coupons/{couponId}/assign | Assign a coupon to a specific customer for later redemption. |
| POST | /api/v1/coupons/validate | Validate coupon applicability during checkout. |
| GET | /api/v1/coupons/{id} | Retrieve detailed coupon metadata including state and limits. |
| POST | /api/v1/coupons/redeem | Redeem a coupon against an order via the redemption workflow. |
| POST | /api/v1/coupons/{couponId}/revoke | Revoke a coupon and document the supplied reason. |
| GET | /api/v1/coupons/{couponId}/redemptions | List redemption history entries for a coupon with pagination. |
| POST | /api/v1/campaigns | Create a promotional campaign with rules and budget controls. |
| GET | /api/v1/campaigns | List campaigns with optional status filtering and pagination. |
| GET | /api/v1/campaigns/{id} | Retrieve full campaign details by identifier. |
| PATCH | /api/v1/campaigns/{id} | Update mutable campaign attributes and rules metadata. |
| POST | /api/v1/campaigns/{id}/activate | Activate a campaign so coupons can be issued. |
| POST | /api/v1/campaigns/{id}/deactivate | Deactivate a campaign, optionally logging the reason. |
| POST | /api/v1/campaigns/{id}/rules | Publish a new rule version for the campaign. |
| GET | /api/v1/campaigns/{id}/metrics | Retrieve performance metrics for a campaign over the requested period. |
| POST | /admin/v1/coupons/rebuild-cache | Clear and rebuild the coupon rule cache for operational recovery. |
| POST | /admin/v1/coupons/replay-outbox | Reset failed coupon outbox events back to pending state. |
| GET | /admin/v1/coupons/health | Return lightweight health information including pending outbox counts. |

## AI Advise Service (`projects/08-ai-advise-service`)

| Method | Path | Description |
| --- | --- | --- |
| POST | /api/v1/recommendations/checkout | Generate checkout-time product recommendations with idempotency support. |
| POST | /api/v1/recommendations/feedback | Submit feedback about a recommendation experience. |
| GET | /api/v1/recommendations/profiles/{customerHash} | Retrieve the recommendation profile for the given customer hash, optionally including history. |
| GET | /internal/health/profile-cache | Provide internal health metrics for profile cache and outbox backlogs. |

## Delivery Service (`projects/09-delivery-service`)

| Method | Path | Description |
| --- | --- | --- |
| POST | /api/v1/shipments | Create a shipment from an order request with optional `Idempotency-Key`, caching the projection on success. |
| POST | /api/v1/shipments/{shipmentId}/labels | Generate or refresh the carrier label for the specified shipment. |
| PATCH | /api/v1/shipments/{shipmentId} | Update shipment status or mutable fields via query parameters and invalidate the cached projection. |
| GET | /api/v1/shipments/{shipmentId} | Retrieve shipment details, preferring the cache before falling back to the database. |
| GET | /api/v1/shipments | List shipments with pageable query support for operations consoles. |
| GET | /api/v1/shipments/{shipmentId}/events | Fetch the chronological event timeline for a shipment. |
| POST | /api/v1/shipments/{shipmentId}/exceptions | Raise a shipment exception with type and metadata, emitting remediation workflow events. |
| GET | /api/v1/shipments/{shipmentId}/exceptions | List all exceptions associated with a shipment for troubleshooting. |
| GET | /api/v1/exceptions/{id} | Retrieve a single shipment exception by identifier. |
| POST | /api/v1/exceptions/{id}/resolve | Resolve an exception by capturing resolution details and closing follow-up tasks. |
| POST | /api/v1/pickups | Reserve a pickup slot for a shipment at a given location. |
| POST | /api/v1/pickups/{shipmentId}/check-in | Register customer arrival for a shipment pickup and validate the pickup token. |
| POST | /api/v1/pickups/{shipmentId}/complete | Mark the pickup as completed and record proof-of-delivery artifacts. |
| POST | /api/v1/pickups/{shipmentId}/reschedule | Request a new pickup window using the supplied `newPickupTime` parameter. |
| POST | /api/v1/pickups/{pickupId}/cancel | Cancel an existing pickup reservation for operational reasons. |
| GET | /api/v1/pickups/{pickupId} | Retrieve pickup details by identifier for staff review. |
| GET | /api/v1/pickups/by-shipment/{shipmentId} | Retrieve pickup details using the shipment identifier. |
| GET | /api/v1/pickup-locations/{locationId}/availability | Return pickup slot availability projections for the specified location and date. |
| POST | /api/v1/webhooks/carriers/{carrierName} | Ingest signed carrier status webhooks with idempotent processing and signature validation. |
| POST | /api/v1/admin/repair/replay-events | Replay failed outbox events between timestamps (requires `SCOPE_delivery.admin`). |
| POST | /api/v1/admin/repair/rebuild-projections | Rebuild cached projections for the requested type (requires `SCOPE_delivery.admin`). |
| POST | /api/v1/admin/repair/reconcile-state | Reconcile cache and database state for the target entity (requires `SCOPE_delivery.admin`). |
| GET | /internal/health | Return internal health diagnostics for the delivery service. |
| GET | /internal/health/outbox | Expose health information for the outbox dispatcher loop. |

*Pickup-related and webhook endpoints honour feature flags (`delivery.features.pickup.enabled`, `delivery.webhooks.enabled`).*

## Support Service (`projects/10-support-service`)

| Method | Path | Description |
| --- | --- | --- |
| POST | /api/v1/support/cases | Create a support case with SLA timers and publish the `Support.Case.Opened` event. |
| GET | /api/v1/support/cases/{caseId} | Retrieve a support case, including notes and attachment metadata. |
| GET | /api/v1/support/cases | List cases with optional status, severity, user, or assignee filters and pagination. |
| POST | /api/v1/support/cases/{caseId}/notes | Append a note to a case; supports optional `Idempotency-Key`. |
| POST | /api/v1/support/cases/{caseId}:assign | Assign a case to an agent, capturing the assignee hash. |
| POST | /api/v1/support/cases/{caseId}:escalate | Escalate a case to the next support tier with an optional reason. |
| POST | /api/v1/support/cases/{caseId}:close | Close a case with resolution code and optional summary. |
| PATCH | /api/v1/support/cases/{caseId} | Update mutable case properties such as category or severity. |
| POST | /api/v1/support/cases/{caseId}/attachments:prepare | Issue a pre-signed upload URL for case attachments. |
| POST | /api/v1/support/cases/{caseId}:snooze | Snooze SLA timers while awaiting external dependencies. |
| POST | /api/v1/support/cases/{caseId}:resume | Resume previously snoozed SLA timers. |
| POST | /api/v1/support/cases/slas:tick | Internal SLA scheduler hook to process timer batches. |
| POST | /api/v1/support/cases/{caseId}:ai-classify | Trigger an AI-powered classification job for the case. |
| POST | /api/v1/support/cases/{caseId}:ai-summarize | Generate an AI-authored summary for the case. |
| POST | /api/v1/support/cases/{caseId}:ai-reply | Request an AI-suggested response for the case, returning 204 when unavailable. |
