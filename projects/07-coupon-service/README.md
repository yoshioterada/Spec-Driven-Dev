# Coupon Service

Coupon and campaign lifecycle management service for the Ski Shop E-commerce Platform.

## Overview

The Coupon Service manages the full lifecycle of promotional campaigns, including:

- Campaign creation and configuration
- Coupon issuance and assignment
- Rule-based discount evaluation using Drools
- Budget tracking and enforcement
- Event-driven integration with other services

## Technology Stack

- **Java 21** with **Spring Boot 3.5.6**

- **PostgreSQL 16** for persistence
- **Redis 7.2** for caching and rate limiting
- **Drools 8** for rule engine
- **Azure Service Bus** for event messaging
- **Liquibase** for database migrations

## Getting Started

### Prerequisites

- Java 21
- Maven 3.9+
- PostgreSQL 16
- Redis 7.2

### Running Locally

1. Set up environment variables or use defaults in `application.yml`

2. Build the service:

```bash
../../mvnw clean package

```text

1. Run the service:

```bash
../../mvnw spring-boot:run

```text

The service will be available at http://localhost:8087

### API Documentation

Swagger UI is available at: http://localhost:8087/swagger-ui.html

OpenAPI specification: http://localhost:8087/v3/api-docs

## Phase 1 Implementation

This initial phase includes:

- ✅ Service bootstrap with Spring Boot
- ✅ PostgreSQL schema with campaigns, rules, and outbox tables
- ✅ Basic campaign administration APIs (create, list, get)
- ✅ Security configuration with OAuth2/JWT
- ✅ Liquibase migrations
- ✅ Basic testing infrastructure

## Phase 2 Implementation

This phase includes:

- ✅ Extended schema with coupon, coupon_customer, coupon_redemption tables
- ✅ Coupon issuance and assignment workflows
- ✅ Basic discount calculation (percentage and fixed amount)
- ✅ Coupon validation for checkout
- ✅ Transactional outbox event publishing
- ✅ Campaign.Coupon.Issued event

## Phase 3 Implementation

This phase includes:

- ✅ Redemption confirmation with budget enforcement
- ✅ Budget domain service for campaign budget management
- ✅ Event consumers for Cart.CheckedOut and Order.Canceled
- ✅ Redemption reversal for order cancellations
- ✅ Admin APIs for cache rebuild and outbox replay
- ✅ Scheduled jobs for campaign activation/deactivation
- ✅ Coupon expiration job with event publishing
- ✅ Campaign.Coupon.Redeemed, Campaign.Coupon.Revoked, and Campaign.Coupon.Expired events

## Phase 4 Implementation

This phase includes:

- ✅ Resilience4j configuration for circuit breakers, retries, bulkheads, and rate limiting
- ✅ Comprehensive metrics service with Micrometer
- ✅ Rate limiting service using Redis for fraud prevention
- ✅ Metrics instrumentation in coupon issuance, validation, and redemption flows
- ✅ Outbox backlog monitoring
- ✅ Test configuration refined for Redis/Cache dependencies
- ⏳ Grafana dashboards (templates ready, deployment pending production)
- ⏳ Chaos engineering tests (deferred to post-launch)

## Phase 5 Implementation

This phase includes:

- ✅ Production readiness checklist completed
- ✅ Deployment guide with progressive rollout strategy
- ✅ Operational runbooks:
  - ✅ Coupon issuance failure
  - ✅ Outbox backlog growth
  - ✅ Fraud spike detection
- ✅ Test configuration issues resolved
- ✅ All tests passing
- ✅ Redis/Cache mock configuration fixed
- ✅ Documentation finalized (API, deployment, operations)
- ✅ Risk assessment completed
- ✅ Security controls documented
- ✅ Disaster recovery procedures documented
- ⏳ Infrastructure provisioning (requires Azure environment)
- ⏳ Load testing at 1.5x peak (requires production-like environment)
- ⏳ Security penetration testing (requires production deployment)
- ⏳ Stakeholder approvals (pending production environment)

## Upcoming Activities

- **Infrastructure Setup**: Azure resource provisioning (AKS, PostgreSQL, Redis, Service Bus)
- **Production Deployment**: Progressive rollout (1% → 10% → 25% → 50% → 100%)
- **Post-Launch Validation**: Load testing, chaos engineering, security assessments

## Documentation

- **[Production Readiness Checklist](docs/PRODUCTION-READINESS.md)** - Complete assessment of production readiness
- **[Deployment Guide](docs/DEPLOYMENT.md)** - Step-by-step deployment instructions with progressive rollout
- **[Runbooks](docs/runbooks/)** - Operational procedures for common incidents:
  - [Coupon Issuance Failure](docs/runbooks/01-coupon-issuance-failure.md)
  - [Outbox Backlog Growth](docs/runbooks/02-outbox-backlog-growth.md)
  - [Fraud Spike Detection](docs/runbooks/03-fraud-spike-detection.md)

### Campaign Management

- `POST /api/v1/campaigns` - Create a new campaign
- `GET /api/v1/campaigns` - List campaigns (with optional status filter)
- `GET /api/v1/campaigns/{id}` - Get campaign details

### Coupon Management

- `POST /api/v1/coupons` - Issue a new coupon
- `POST /api/v1/coupons/{id}/assign` - Assign coupon to customer
- `POST /api/v1/coupons/validate` - Validate coupon for checkout
- `GET /api/v1/coupons/{id}` - Get coupon details
- `POST /api/v1/coupons/redeem` - Redeem a coupon
- `POST /api/v1/coupons/{id}/revoke` - Revoke a coupon

### Admin APIs

- `POST /admin/v1/coupons/rebuild-cache` - Rebuild the coupon cache
- `POST /admin/v1/coupons/replay-outbox` - Replay failed outbox events
- `GET /admin/v1/coupons/health` - Service health check

## Testing

Run tests with:

```bash
../../mvnw test

```text

## License

Copyright (c) 2025 Ski Shop Platform
