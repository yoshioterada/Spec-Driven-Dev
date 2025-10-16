# Appendix Author Completion Checklist

Use this checklist before marking a service specification as READY FOR REVIEW. Each appendix item must be either completed or explicitly marked N/A with justification. Link evidence (e.g., load test report, Prometheus dashboard, contract test run) where applicable.

## A. Pagination & Listing

- [ ] Cursor encoding documented (opaque, base64url)
- [ ] Request & response JSON example included
- [ ] Default + max `limit` described (≤100 unless justified)
- [ ] Edge case handling (empty, end, deleted items) stated
- [ ] Ordering/tie-break rule stated
- [ ] Reason for not using offset-based pagination (if asked) provided

## B. Outbox Retention & DLQ Handling

- [ ] Retention window days + rationale
- [ ] Purge cron expression & failure alert
- [ ] DLQ thresholds (size, age, first-seen) numeric
- [ ] Metrics table (name, purpose, threshold, action) present
- [ ] Replay procedure (batch size, rate limit, idempotency mention)
- [ ] Post-replay prevention actions listed

## C. Testing Strategy

- [ ] Layer table (Layer, Tools, Trigger, Exit Criteria)
- [ ] Risk→Test matrix (≥ top 5 risks)
- [ ] Contract test tooling & schema diff gate noted
- [ ] Performance scenario list + thresholds align with SLOs
- [ ] Chaos experiments candidates listed with rollback plan
- [ ] Coverage target & (optional) mutation score target listed

## D. Feature Flags Summary

- [ ] Catalog table entries have owner & sunset date
- [ ] Each flag lists KPI + guardrail metric
- [ ] Rollout stages defined (1%→10%→25%→50%→100% or rationale)
- [ ] Rollback triggers explicit
- [ ] Removal plan defined for each non-permanent flag

## E. Configuration Properties

- [ ] Table includes default, range/enum, purpose
- [ ] Sensitive fields flagged; masking rule defined
- [ ] Hot reload support flagged per property
- [ ] Change strategy & rollback steps for risky props
- [ ] Validation constraints described (fail-fast)

## F. Security & Data Classification

- [ ] Classification table covers all persisted PII
- [ ] Protection (encrypt/hash/mask) chosen per field
- [ ] Threat matrix entries have mitigation + residual risk
- [ ] Residual risk review date set
- [ ] Logging redaction policy referenced

## G. Resilience & Capacity

- [ ] Timeout & retry policy per external dependency
- [ ] Circuit breaker thresholds numeric (failure %, window, open duration)
- [ ] Backoff formula (base, multiplier, jitter) documented
- [ ] Capacity baseline (steady & peak RPS, concurrency) sourced
- [ ] Degradation/fallback behaviors list present

## H. DLQ / Outbox Triage Runbook

- [ ] Detection metrics & thresholds table
- [ ] Triage steps enumerated (≤10 actionable steps)
- [ ] Decision tree or criteria for replay vs discard
- [ ] Replay process documents throttle & monitoring metrics
- [ ] Communication template reference included
- [ ] Closure checklist (alerts cleared, metrics baseline, RCA ticket) provided

## Cross-Cutting References

- [ ] Conventions doc referenced where patterns overlap (idempotency, events)
- [ ] Metric names follow naming convention (e.g., domain.entity.metric)
- [ ] No sensitive secrets or raw PII in examples
- [ ] All tables render without markdown lint errors

## Sign-Off

- Author: __________________ Date: __________
- Reviewer: ________________ Date: __________
- Exceptions Documented (link): __________________________
