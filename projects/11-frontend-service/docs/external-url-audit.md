# External URL Input Audit

_Last reviewed: 2025-10-19_

## Summary

A review of the current NestJS 10 codebase identified **no API endpoints** that accept external URLs from clients via query parameters, request bodies, or headers. Existing inputs are limited to primitive identifiers (user IDs, cursors, segments, reasons) that do not contain URL data.

## Endpoint Inventory

| Endpoint | Method | Parameters Checked | Accepts External URL? | Notes |
|----------|--------|--------------------|------------------------|-------|
| `/api/v1/customer/home` | GET | headers (`Idempotency-Key`) | No | Fetches cached aggregate data only. |
| `/api/v1/customer/orders` | GET | query (`cursor`, `limit`) | No | Pagination tokens only. |
| `/api/v1/customer/sessions/context` | GET | none | No | Uses authenticated user context only. |
| `/api/v1/customer/sessions/invalidate` | POST | headers (`Idempotency-Key`) | No | Queues session invalidation. |
| `/api/v1/customer/notifications/badges` | GET | none | No | Returns badge counts. |
| `/api/v1/customer/coupons/eligible` | GET | query (`segment`) | No | Filters by predefined segment identifiers. |
| `/api/v1/customer/sessions/heartbeat` | POST | none | No | Placeholder heartbeat endpoint. |
| `/api/v1/admin/operations/dashboard` | GET | none | No | Admin analytics only. |
| `/api/v1/admin/cases/queues` | GET | none | No | Support case queue summary. |
| `/api/v1/admin/inventory/alerts` | GET | none | No | Inventory notifications. |
| `/api/v1/admin/sessions/revoke` | POST | body (`targetUserId`, `reason`) | No | Accepts user identifiers and free-text reason (sanitized downstream). |
| `/api/v1/admin/feature-flags/evaluate` | GET | none | No | Evaluates feature flags based on roles/scopes. |
| `/api/v1/common/sse` | SSE | query (`channel`) | No | Channels are pre-defined logical topics. |
| `/health` | GET | none | No | Liveness probe only. |
| `/metrics` | GET | none | No | Aggregated Prometheus metrics. |

## Defensive Guidance

- Reuse the `class-validator` and DTO patterns when introducing new endpoints that accept URLs. Add `@IsUrl({ protocols: ['https'], require_tld: true })` (or the custom `NormalizedUrl` decorator if the project introduces one) to enforce schema-level validation.
- Consider introducing a reusable `SafeUrlPipe` once there is a concrete need to accept URLs from clients. The pipe should:
  - Reject non-HTTPS schemes.
  - Normalize and log the hostname/path for auditing.
  - Strip query fragments or apply allow-lists if necessary.
- Update this audit whenever new endpoints or parameters are added that may consume external URLs.

## Next Review

- Re-run this inventory as part of the next quarterly security review or before shipping features that accept webhooks/redirect URLs.
