# Phase 4 Implementation Plan - Resilience & Observability

## Overview

Phase 4 focuses on hardening the Delivery Service for production workloads through enhanced resilience patterns, comprehensive observability, safety automation, and chaos engineering validation.

**Objectives**:

- Harden resilience envelopes for all external dependencies
- Complete observability stack with dashboards, alerts, and synthetic probes
- Implement repair utilities and safety automation
- Validate system behavior under failure scenarios

## Implementation Approach

Phase 4 will be delivered in **4 increments** with validation at each stage:

### Increment 1: Resilience Policy Tuning & Bulkheads

**Estimated Effort**: 3-4 hours

**Deliverables**:

- Fine-tuned Resilience4j configurations for carrier, Redis, database
- Thread pool bulkheads for isolation
- Rate limiters for external API calls
- Fallback implementations with feature flag toggles
- Configuration externalization

**Files Created** (~8 files):

- `ResilienceConfiguration.java` - Centralized Resilience4j config
- `BulkheadConfiguration.java` - Thread pool and semaphore bulkheads
- `RateLimiterConfiguration.java` - Rate limiting policies
- `FallbackService.java` - Fallback implementations
- `application-resilience.yaml` - Resilience configuration profiles
- Unit tests for resilience behavior

**Success Criteria**:

- All adapters have configured circuit breakers, retries, timeouts
- Bulkheads prevent thread pool exhaustion
- Rate limiters prevent API quota violations
- Fallback paths log feature flag usage

### Increment 2: Metrics, Dashboards & Alerting

**Estimated Effort**: 4-5 hours

**Deliverables**:

- Custom Micrometer metrics for domain KPIs
- Grafana dashboard JSON definitions
- Alert rule configurations
- Health indicators for dependencies
- Prometheus metrics exposition

**Files Created** (~12 files):

- `MetricsConfiguration.java` - Custom metrics registry
- `ShipmentMetrics.java` - Shipment lifecycle metrics
- `PickupMetrics.java` - Pickup operation metrics
- `CarrierMetrics.java` - Carrier integration metrics
- `OutboxMetrics.java` - Outbox dispatcher metrics
- `grafana/shipment-dashboard.json` - Shipment operations dashboard
- `grafana/carrier-dashboard.json` - Carrier health dashboard
- `grafana/pickup-dashboard.json` - Pickup utilization dashboard
- `grafana/exception-dashboard.json` - Exception trends dashboard
- `prometheus/alerts.yaml` - Alert rule definitions
- Health indicator implementations
- Integration tests for metrics

**Metrics to Implement**:

- `fulfillment.shipment.create.latency` (p50, p95, p99)
- `fulfillment.carrier.api.failure_rate` (by carrier)
- `fulfillment.outbox.dispatch.lag` (p95)
- `fulfillment.pickup.capacity.utilization` (by location)
- `fulfillment.shipment.exception.rate` (by type/severity)
- `delivery.outbox.heartbeat` (counter)

**Success Criteria**:

- Metrics exposed at `/actuator/prometheus`
- Dashboards visualize golden signals + domain KPIs
- Alert rules validate in Prometheus test mode
- Health indicators fail gracefully on dependency issues

### Increment 3: Synthetic Probes & Repair Utilities

**Estimated Effort**: 3-4 hours

**Deliverables**:

- Synthetic probes for critical paths
- Repair utilities for operational recovery
- Admin APIs with security controls
- Audit logging for repair operations

**Files Created** (~10 files):

- `SyntheticProbeService.java` - Probe orchestration
- `CarrierLabelSmokeProbe.java` - Carrier API health check
- `PickupCheckInProbe.java` - Pickup flow validation
- `OutboxHeartbeatProbe.java` - Outbox dispatcher health
- `RepairUtilityService.java` - Repair operations
- `OutboxReplayService.java` - DLQ message replay
- `ProjectionRebuildService.java` - Cache rebuild
- `ReconciliationService.java` - Data consistency checks
- `AdminController.java` - Secured admin endpoints
- Integration tests for probes and utilities

**Success Criteria**:

- Probes execute on schedule and report health
- Repair utilities require dual-approval workflow
- All repair operations emit audit events
- Integration tests validate repair scenarios

### Increment 4: Chaos Engineering & Documentation

**Estimated Effort**: 2-3 hours

**Deliverables**:

- Chaos experiment configurations
- Runbook documentation
- Recovery validation
- Safety automation toggle logic

**Files Created** (~6 files):

- `chaos/carrier-latency-experiment.yaml` - Carrier delay injection
- `chaos/redis-outage-experiment.yaml` - Redis failure scenario
- `chaos/servicebus-throttle-experiment.yaml` - Message bus throttling
- `SafetyAutomationService.java` - Automated safety toggles
- `docs/runbooks/carrier-outage.md` - Carrier failure runbook
- `docs/runbooks/outbox-backlog.md` - Outbox recovery runbook
- `docs/runbooks/pickup-desync.md` - Pickup capacity issues
- `docs/runbooks/safety-breach.md` - Safety automation response

**Success Criteria**:

- Chaos experiments demonstrate graceful degradation
- Recovery times meet SLO targets (<15 min)
- Safety automation toggles activate based on telemetry
- Runbooks validated via tabletop exercises

## Phase 4 Exit Criteria

**All Increments Complete**:

- ✅ Resilience policies tuned and validated
- ✅ Observability stack operational (metrics, dashboards, alerts)
- ✅ Synthetic probes passing acceptance thresholds
- ✅ Repair utilities secured and audited
- ✅ Chaos drills completed with recovery validated
- ✅ Runbooks finalized and operations sign-off obtained
- ✅ Logs/traces reviewed for privacy compliance

**Ready for Phase 5**: Production hardening, load testing, security assessment, DR validation, and progressive rollout.

## Incremental Delivery Timeline

| Increment | Focus | Effort | Files | Exit Criteria |
|-----------|-------|--------|-------|---------------|
| 1 | Resilience Tuning | 3-4h | ~8 | Circuit breakers, bulkheads, rate limiters operational |
| 2 | Metrics & Dashboards | 4-5h | ~12 | Grafana dashboards live, alerts configured |
| 3 | Probes & Repair | 3-4h | ~10 | Synthetic probes passing, repair utils secured |
| 4 | Chaos & Runbooks | 2-3h | ~6 | Chaos experiments pass, runbooks validated |

**Total Estimated Effort**: 12-16 hours of focused implementation

## References

- Implementation Plan: `imple-plan/09-Delivery-Service-PLAN.md`
- Spec Document: `design-docs/09-Delivery-Service.md`
- Platform Guardrails: `design-docs/ski-shop-spec.md`
