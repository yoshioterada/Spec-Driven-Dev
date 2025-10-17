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
```

3. Run the service:
```bash
../../mvnw spring-boot:run
```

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

## Upcoming Phases

- **Phase 2**: Rule engine integration, coupon issuance, event publication
- **Phase 3**: Redemption workflow, budget control, external event handling  
- **Phase 4**: Resilience patterns, observability, fraud detection
- **Phase 5**: Production hardening, load testing, progressive rollout

## API Endpoints

### Campaign Management

- `POST /api/v1/campaigns` - Create a new campaign
- `GET /api/v1/campaigns` - List campaigns (with optional status filter)
- `GET /api/v1/campaigns/{id}` - Get campaign details

## Testing

Run tests with:
```bash
../../mvnw test
```

## License

Copyright (c) 2025 Ski Shop Platform
