# Phase 3 Implementation Plan - Delivery Service

**Date**: 2025-10-17  
**Status**: 🚧 READY TO START

## Phase 3 Overview

Phase 3 focuses on pickup orchestration, exception handling workflows, saga participation, and external integrations. This is a substantial phase that builds upon the foundation from Phases 1 and 2.

## Scope Summary

### Core Features

1. **Pickup Orchestration** - Store and locker pickup workflows
2. **Exception Handling** - Exception classification and compensation
3. **Event Consumers** - Integration with Payment, Order, Support services
4. **Carrier Webhooks** - Inbound status updates from carriers
5. **Additional Events** - Picked, InTransit, Delivered, ExceptionRaised
6. **CQRS Read Models** - Optimized query projections

## Implementation Approach

Given the scope, Phase 3 will be implemented incrementally:

### Increment 1: Pickup Orchestration Foundation

- [ ] PickupApplicationService
- [ ] Pickup REST APIs (reserve, check-in, complete, reschedule)
- [ ] Pickup location capacity management
- [ ] Redis-backed pickup projections

### Increment 2: Exception Handling

- [ ] ExceptionDomainService
- [ ] Exception classification logic
- [ ] Compensation recommendation engine
- [ ] Support escalation integration

### Increment 3: Event Consumers

- [ ] Payment.Payment.Captured consumer
- [ ] Order.Shipment.Cancelled consumer
- [ ] Support.Case.Escalated consumer
- [ ] Notification.Message.DeadLettered consumer

### Increment 4: Carrier Webhooks

- [ ] Webhook ingestion endpoints
- [ ] HMAC signature verification
- [ ] Idempotency via Redis
- [ ] Status update processing

### Increment 5: Additional Events & Read Models

- [ ] Extended AsyncAPI contracts
- [ ] New event types
- [ ] CQRS read models
- [ ] Admin projection rebuild APIs

## Key Technical Considerations

### Pickup Orchestration

- **Capacity Management**: Redis Lua scripts for atomic updates
- **Feature Flags**: `FEAT_FULFILL_LOCKER` for controlled rollout
- **QR Code Integration**: Check-in workflow support
- **Locker Adapter**: External locker provider integration

### Exception Handling

- **Classification**: Automated exception categorization
- **Compensation**: Refund/reshipment recommendations
- **Support Integration**: Automatic case creation
- **Notification Triggers**: Customer communication workflows

### Event Consumers

- **Idempotency**: Redis-based deduplication
- **Saga Coordination**: State machine for multi-service workflows
- **Fraud Holds**: Integration with Payment service
- **Cancellation Flows**: Order cancellation handling

### Carrier Webhooks

- **Security**: HMAC-SHA256 signature verification
- **Reliability**: Idempotency keys for duplicate prevention
- **Event Correlation**: Tracking number to shipment mapping
- **Status Mapping**: Carrier-specific to internal status translation

## Database Schema Changes

New tables required for Phase 3:

```sql
-- Pickup location capacity tracking
CREATE TABLE pickup_location_capacity (
    location_id VARCHAR(50) PRIMARY KEY,
    max_capacity INTEGER NOT NULL,
    current_reserved INTEGER DEFAULT 0,
    timezone VARCHAR(50),
    operating_hours JSONB
);

-- Exception tracking
CREATE TABLE shipment_exception (
    id VARCHAR(26) PRIMARY KEY,
    shipment_id VARCHAR(26) NOT NULL,
    exception_type VARCHAR(50) NOT NULL,
    severity VARCHAR(20) NOT NULL,
    description TEXT,
    compensation_recommendation JSONB,
    support_case_id VARCHAR(50),
    resolved BOOLEAN DEFAULT FALSE,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);

-- Webhook audit log
CREATE TABLE carrier_webhook_log (
    id VARCHAR(26) PRIMARY KEY,
    carrier_code VARCHAR(50) NOT NULL,
    tracking_number VARCHAR(100),
    payload JSONB NOT NULL,
    signature VARCHAR(255),
    processed BOOLEAN DEFAULT FALSE,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL
);
```

## Testing Strategy

### Unit Tests

- Pickup service logic
- Exception classification algorithms
- Compensation calculation
- Event consumer handlers

### Integration Tests

- Pickup reservation and check-in flows
- Exception escalation to Support
- Event consumer end-to-end processing
- Carrier webhook processing pipeline

### Contract Tests

- Event schema validation
- Consumer compatibility
- API contract verification

## Estimated Effort

- **Increment 1 (Pickup)**: ~3-4 hours
- **Increment 2 (Exceptions)**: ~2-3 hours
- **Increment 3 (Consumers)**: ~2-3 hours
- **Increment 4 (Webhooks)**: ~2-3 hours
- **Increment 5 (Events/Models)**: ~2-3 hours

**Total Estimated**: 11-16 hours of focused implementation

## Dependencies

- Phase 1 & 2 complete ✅
- Redis operational
- PostgreSQL with Liquibase
- Testcontainers for integration tests

## Risks & Mitigations

| Risk | Mitigation |
|------|-----------|
| Locker provider integration complexity | Use adapter pattern with sandbox mode |
| Saga coordination failures | Implement compensating transactions |
| Webhook authentication issues | Comprehensive signature validation testing |
| Capacity race conditions | Redis Lua scripts for atomicity |
| Event ordering problems | Use correlation IDs and saga state tracking |

## Success Criteria

- [ ] All pickup flows operational with capacity management
- [ ] Exception handling automatically creates Support cases
- [ ] Event consumers process messages idempotently
- [ ] Carrier webhooks update shipment status correctly
- [ ] All integration tests passing
- [ ] AsyncAPI contracts validated
- [ ] Feature flags enable controlled rollout

## Next Steps

1. Confirm implementation approach
2. Start with Increment 1 (Pickup Orchestration)
3. Validate each increment before proceeding
4. Iterative delivery with testing at each stage

---

**Prepared By**: GitHub Copilot Agent  
**Date**: 2025-10-17  
**Ready for**: User confirmation to proceed with implementation
