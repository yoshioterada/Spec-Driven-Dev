# Common Appendices Guidance (A–H)

This fragment centralizes canonical author guidance for common appendices shared across all service / platform specs.
Goals:

- DRY: Edit here first; individual spec files must reference (link / include) instead of duplicating full text.
- Consistency: Uniform purpose, required elements, acceptance checklist, and anti‑patterns per appendix (A–H).
- Auditability: Single change point simplifies reviews, diffing, and knowledge transfer.

Author usage:

1. When drafting a spec, include only a brief local pointer (e.g., “See Common Appendices Guidance (A–H) v<date>”).
2. If a domain needs an allowed deviation, document the delta (Justification, Risk, Sunset Date) rather than copying and editing.
3. Keep additions minimal: propose new checklist items or metrics here, then reference them everywhere else.
4. After major incidents or architecture decisions, revisit the relevant appendix section and update root guidance first.

Change control:

- Every substantive edit should note rationale in commit message (prefix: APPENDIX:<Letter>: <summary>).
- Breaking expectation changes (e.g., raising max pagination limit) require: impact note, migration guidance, review sign‑off.

Do NOT:

- Paste entire appendix text into individual specs.
- Diverge silently (untracked local tweaks).
- Introduce overlapping or conflicting checklist items outside this fragment.

Lifecycle:

- Quarterly scheduled review or ad‑hoc after SEV1/SEV2 postmortem outcomes.
- Version tagging optional (e.g., comment in consuming docs with short commit hash).

Outcome: A single, authoritative, versioned source ensuring appendices remain coherent, up to date, and enforceable across the platform.

---

## Appendix A. Pagination & Listing Guidance

**Purpose**: Ensure consistent, stable, low‑coupling pagination contracts across services.

**Include**:

- Contract shape example (request params, response envelope)
- Cursor encoding strategy (opaque, base64url, fields included)
- Default `limit`, maximum enforced limit, validation rules
- Ordering semantics (stable deterministic, tie-break with ULID/ID)
- Edge case handling (empty page, terminal cursor, deleted items between pages)
- Caching / conditional request interaction (ETag, If-None-Match)

**Checklist**:

- [ ] Cursor opaque (no leaking internal field names)
- [ ] Max limit ≤ 100 (unless exception documented)
- [ ] Example shows `next_cursor` null at end
- [ ] Addresses race (deleted/inserted records) behavior

**Anti-Patterns**:

- Exposing raw DB offsets or sequential IDs in cursors (leaks internals, fragile after deletes/inserts).
- Mixing page-based (page,size) and cursor-based styles in the same endpoint or response.
- Embedding mutable fields (e.g., lastModified) in cursor without versioned snapshot → churn, gaps, duplicates.
- Omitting deterministic secondary tiebreak (e.g., ULID/ID) for stable ordering → duplicate or skipped items.
- Accepting unlimited or excessively large limit when client omits/abuses the parameter.
- Using non-opaque (JSON or field=val pairs) cursor encodings that couple clients to internal schema.
- Regenerating a new cursor when no further results exist instead of returning null (forces pointless follow call).
- Returning items out of requested sort order after deletions/inserts due to missing revalidation logic.
- Ignoring ETag / If-None-Match causing re-fetch of unchanged pages and wasted bandwidth.
- Mixing filtering parameters that alter sort set mid-pagination without invalidating prior cursors.

---

## Appendix B. Outbox Retention & DLQ Handling

**Purpose**: Standardize reliable event publication operations, triage, and retention hygiene.

**Include**:

- Retention window rationale (e.g., 7 days = >99.9% consumer retry horizon)
- Purge job schedule & failure alerting
- DLQ thresholds: size, age, error rate, first-seen timestamp vs now
- Metrics & alerts table (name, purpose, threshold, action)
- Replay procedure summary (idempotency safeguards, batch size, backoff)
- Prevention actions post-replay (root cause remediation categories)

**Checklist**:

- [ ] Retention window justified
- [ ] Purge cron documented
- [ ] Replay steps reference idempotency key
- [ ] DLQ alert thresholds numeric & actionable

**Anti-Patterns**: Blind mass replay without throttle; deleting DLQ events without forensic capture; infinite retry loops.

---

## Appendix C. Testing Strategy

**Purpose**: Map risk surfaces to concrete automated test layers ensuring regression and contract safety.

**Include**:

- Layer table (Layer, Tools, Trigger (PR/nightly), Exit Criteria)
- Risk→Test matrix (Risk, Layer(s), Rationale)
- Contract test tooling & schema diff gate explanation
- Performance SLO test (k6/Gatling) scenario list & thresholds
- Chaos experiment seeds (latency injection, broker delay)
- Coverage & mutation score targets (if used)

**Checklist**:

- [ ] Each high severity risk tied to ≥1 automated suite
- [ ] Contract test gate described
- [ ] Performance thresholds align with SLO doc
- [ ] Chaos scope limited + rollback plan

**Anti-Patterns**: Only unit tests; unowned flaky tests; performance test with no pass/fail gate.

---

## Appendix D. Feature Flags Summary

**Purpose**: Govern temporary toggles with clear rollout, observability, and retirement.

**Include**:

- Catalog table (Flag, Purpose, Type FEAT/OPS/SAFE, Default, Owner, KPIs, Guardrails, Rollout Plan, Sunset Date)
- Rollout stages & required metrics stability per stage
- Rollback triggers (error %, latency p95, conversion dip, DLQ growth)
- Removal plan (code paths cleanup within X days of full enable)

**Checklist**:

- [ ] Each flag has owner & sunset date ≤ 90 days
- [ ] KPI & guardrail metric named
- [ ] Rollback trigger explicit & measurable
- [ ] Removal plan defined

**Anti-Patterns**: Permanent flags; missing owner; enabling 100% without staging; no rollback metric.

---

## Appendix E. Configuration Properties

**Purpose**: Provide authoritative, auditable catalog of runtime tunables & their change safety.

**Include**:

- Table (Property, Default, Range/Enum, Purpose, Hot Reload (Y/N), Sensitive (Y/N), Source, Change Strategy, Rollback Steps)
- Sensitive handling & masking policy
- Validation constraints & startup fail-fast behavior
- Change governance (who approves, logging requirement)

**Checklist**:

- [ ] Each property lists source & sensitivity
- [ ] Unsafe changes have rollback steps
- [ ] Ranges validated at startup
- [ ] Sensitive values never logged in cleartext

**Anti-Patterns**: Undocumented env vars; dynamic reload of security-critical secrets; logging plaintext credentials.

---

## Appendix F. Security & Data Classification

**Purpose**: Embed least privilege & data protection early in the service lifecycle.

**Include**:

- Classification table (Entity.Field, Class (PUBLIC/PII/SENSITIVE_ORDER/etc), Protection (Encrypt|Hash|Mask|None), Justification)
- Threat matrix (Threat, Vector, Mitigation, Residual Risk, Review Date)
- Key rotation & secret retrieval pattern (reference central policy)
- Logging redaction rules & hash salt management

**Checklist**:

- [ ] All PII fields listed
- [ ] Mitigations mapped to each threat
- [ ] Residual risk has next review date
- [ ] Logging policy references hashing/redaction

**Anti-Patterns**: Generic “encrypt everything” with no rationale; missing residual risk acknowledgment; storing raw PII in cache without TTL.

---

## Appendix G. Resilience Overrides & Capacity Baselines

**Purpose**: Document rationale for timeouts, retries, circuit breakers, and capacity assumptions.

**Include**:

- Table (Operation, Timeout, Retry Policy, Circuit Breaker Threshold, Fallback, Notes)
- Derivation: timeout = remote p95 * factor
- Backoff formula (exponential + jitter numbers)
- Capacity baseline (steady RPS, peak RPS, concurrency, message throughput)
- Degradation / graceful fallback playbook

**Checklist**:

- [ ] All external calls have timeout & retry policy
- [ ] Circuit breaker thresholds numeric
- [ ] Capacity numbers sourced (load test / forecast)
- [ ] Fallback path safe & observable

**Anti-Patterns**: Unlimited retries; same timeout for all dependencies; no jitter; unbounded thread pools.

---

## Appendix H. DLQ / Outbox Triage Runbook

**Purpose**: Provide deterministic, low-risk recovery steps for failed message publishing or processing.

**Include**:

- Detection table (Signal, Threshold, Alert Channel)
- Triage steps (validate infra, isolate cause, snapshot DLQ, choose strategy)
- Decision tree (Replay vs Discard vs Patch)
- Replay procedure (batch size, rate limit, idempotency verification)
- Communication template (internal + external if user impact)
- Closure checklist (alerts cleared, metrics baseline, RCA ticket filed)

**Checklist**:

- [ ] Thresholds numeric & alertable
- [ ] Replay includes safety throttle
- [ ] Communications template referenced
- [ ] Closure tasks enumerated

**Anti-Patterns**: Immediate replay at max speed; deleting DLQ without audit; replay without monitoring metrics.

---

## Maintenance

- Update this fragment first; avoid duplicating full text in individual specs.
- Review cadence: quarterly or after significant production incident.
