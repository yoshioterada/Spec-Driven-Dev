# Phase 4 Liquibase ER Review (2025-10-02)

## Summary

- **Scope reviewed:** `db.changelog-master.yaml` (change sets 0001–0005). The inventory schema covers stock ledger, reservation ledger, bundle composition, replenishment, return holds, and outbox metadata. Dev-only sample data is provided via change set `0005`.
- **Design alignment:** Core entities and constraints match the detailed design spec (`design-docs/03-Inventory-Management-Service.md`). Key integrity rules (PK, unique constraints, indexes) are in place to support reservation flows, bundle management, and observability.
- **Not yet implemented:** Product projection schema (`inventory_product.*`) outlined in the update spec is pending. That change will introduce additional Liquibase scripts (`V0005__product_projection.yaml`) in Phase A of the update plan.

## Table & Constraint Highlights

| Table | Purpose | Key Constraints / Notes |
| --- | --- | --- |
| `inventory.stock_item` | Canonical stock ledger per SKU, warehouse, channel | ULID PK, unique (sku, warehouse, channel), availability index `idx_stock_item_available` |
| `inventory.stock_snapshot` | Time-series snapshots for analytics | FK implied via business keys; index on (sku, snapshot_time) |
| `inventory.bundle` / `inventory.bundle_component` | Bundle definitions and composition | Unique bundle SKU, FK bundle_component→bundle, unique (bundle_id, component_sku) |
| `inventory.reservation` | Reservation lifecycle state | ULID PK, unique (order, sku, warehouse, status), indexes on status/expiry and order, audit columns |
| `inventory.reservation_history` | Audit trail per reservation | FK to reservation, occurs-at timestamp |
| `inventory.stock_adjustment` | Manual/automated adjustments | FK to stock_item, composite index on (sku, warehouse, created_at) |
| `inventory.replenishment_suggestion` | Safety stock-driven suggestions | Unique (sku, warehouse, status), status index |
| `inventory.return_hold` | Pending return inventory | Unique (rma_id, reservation_id), indexes for status and sku/warehouse |
| `inventory.outbox_event` | Transactional outbox | ULID PK, index (status, created_at), metadata columns for tracing/correlation |

## Identified Gaps / Follow-ups

1. **Timestamp defaults:** Consider adding database-side defaults (`DEFAULT CURRENT_TIMESTAMP`) to reduce reliance on application-provided values.
2. **Referential integrity for reservations:** `reservation` currently lacks direct FK to `stock_item`. This is intentional per design (avoids tight coupling); document rationale in ADR if not already captured.
3. **Partitioning strategy:** Not required yet; revisit once telemetry indicates large volume for snapshot or history tables.
4. **Product projection schema:** Separate change set (`inventory_product` schema) remains a Phase A deliverable per update plan.

## Dev Sample Data Change Set

- Added `db/changelog/changesets/0005-dev-sample-data.yaml` (context `dev,local`).
- Seeds representative rows across stock items, bundles, reservations, adjustments, replenishment, return holds, and outbox.
- Uses `ON CONFLICT DO NOTHING` to allow repeated executions without errors.

### Applying Sample Data Locally

```bash
./mvnw -pl :inventory-management-service liquibase:update -Dliquibase.contexts=dev
```

- Ensure PostgreSQL instance for local development is running and the `inventory` schema is empty/initialized prior to seeding.
- The change set is tagged with `labels: sample-data` for future targeting (e.g., `-Dliquibase.labels=sample-data`).

## Next Steps

1. Author Liquibase change set for product projection (`inventory_product` schema) as specified in the update spec.
2. Extend ER review once product projection scripts are available to validate cross-schema boundaries and checksum metadata.
3. Capture timestamp default considerations in an ADR or technical note if we decide to alter schema defaults.
