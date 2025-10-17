# Point Service OpenAPI Documentation

The Point Service exposes RESTful APIs documented using OpenAPI 3.0 specification.

## Accessing the Documentation

When the service is running, you can access:

- **Swagger UI**: <http://localhost:8086/swagger-ui.html>
- **OpenAPI JSON**: <http://localhost:8086/api-docs>

## API Overview

### Loyalty Query Endpoints

#### Get Customer Balance

```text
GET /api/v1/loyalty/customers/{customerId}/balance

```text

Returns the current point balance and tier for a customer.

**Response:**

```json
{
  "customerId": "01h3k4n5m6p7q8r9s0t1u2v3w4",
  "availablePoints": 1500,
  "reservedPoints": 0,
  "tier": "SILVER",
  "updatedAt": "2025-10-16T10:30:00Z"
}

```text

#### Get Journal Entries

```text
GET /api/v1/loyalty/customers/{customerId}/journal?page=0&size=20

```text

Returns paginated journal entries showing all point transactions for a customer.

### Loyalty Command Endpoints

#### Accrue Points (Admin)

```text
POST /api/v1/loyalty/customers/{customerId}/accruals
Content-Type: application/json
X-Performed-By: <admin@example.com>

{
  "points": 500,
  "reason": "Purchase bonus",
  "referenceId": "ORDER-12345"
}

```text

Manually accrue points for a customer. This is typically used by admin users or triggered by order completion events.

**Response:** 202 Accepted

## Domain Models

### TierLevel

- `BRONZE` - Entry level
- `SILVER` - Intermediate level
- `GOLD` - Advanced level
- `PLATINUM` - Premium level

### JournalType

- `ACCRUAL` - Points added
- `DEDUCTION` - Points removed
- `REVERSAL` - Transaction reversed
- `EXPIRATION` - Points expired
- `ADJUSTMENT` - Manual adjustment

## Error Responses

The API follows RFC7807 Problem JSON format for errors:

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Points must be at least 1",
  "instance": "/api/v1/loyalty/customers/123/accruals"
}

```text

## Future Endpoints (Phase 2+)

The following endpoints will be added in future phases:

- `POST /api/v1/loyalty/customers/{customerId}/redemptions` - Initiate point redemption
- `DELETE /api/v1/loyalty/redemptions/{reservationId}` - Cancel redemption
- `GET /api/v1/loyalty/customers/{customerId}/tier` - Get tier information
- `GET /api/v1/loyalty/customers/{customerId}/expirations` - Get upcoming expirations
- `POST /admin/v1/loyalty/replay-outbox` - Admin: Replay outbox events
- `POST /admin/v1/loyalty/rebuild-projection` - Admin: Rebuild balance projection

See the [Implementation Plan](../../../imple-plan/06-Point-Service-PLAN.md) for details.
