# Inventory Management Service – Observability Assets

This directory captures the dashboards, alert rules, and import steps required to monitor the product synchronisation pipeline introduced in Phase B of the update spec.

| Asset | Description |
| --- | --- |
| `grafana/inventory-product-sync-phaseb.json` | Grafana dashboard (UID `inventory-sync-phaseb`) visualising catalog event throughput, sync latency, projection lag, and Service Bus DLQ depth for the product synchronisation module. |
| `azure-monitor-alerts.json` | Azure Monitor metric alerts covering product sync failure bursts, sustained DLQ growth, and projection lag regression. |
| `alerts` (`INV-BundleAvailability-409Rate`) | Azure Monitor rule (severity 3) that watches for repeated 409 responses from bundle availability once `SAFE_INV_BUNDLE_AVAILABILITY_INACTIVE` is live. |
| `terraform/` | Terraform stub that provisions the dashboard and alerts (and optionally creates an action group). |
| `synthetic-probes/product-projection-healthcheck.sh` | HTTPS probe verifying a known SKU projection and optional sync lag threshold. |
| `synthetic-probes/product-sync-metric-lag.sh` | Prometheus probe ensuring the average projection lag stays under the configured ceiling. |

## Usage

1. **Dashboards**
   - Import the JSON via Grafana (`Dashboards → Import → Upload JSON`).
   - Set datasource mapping to the primary Prometheus instance (`prometheus-primary`).
   - Tag the dashboard `inventory` and `product-sync` for on-call rotation visibility.

2. **Azure Monitor Alerts**
   - Replace placeholder subscription/resource identifiers with your environment specifics.
   - Apply using `az monitor metrics alert create` or through IaC (Terraform/Bicep) modules.
   - `INV-BundleAvailability-409Rate` monitors `http_server_requests_seconds_count` filtered to `/api/v1/inventory/bundles/*/availability` with `status=409`. It fires (SEV3) when more than 15 conflicts occur within 5 minutes, signalling an unprepared consumer post-flag rollout.
   - Ensure action groups route SEV2 alerts to PagerDuty service `sre-inventory` and SEV3 to `ops-catalog-sync` (and add `inventory-product` if your environment splits API vs. sync ownership).

3. **Terraform (Optional)**
   - Change directory to `ops/observability/terraform` and copy `terraform.tfvars.example` (create your own) with environment-specific values.
   - Run `terraform init`, `terraform plan`, and `terraform apply` to push dashboards/alerts via IaC.
   - Output values expose the dashboard UID and Azure alert IDs for change tracking.

4. **Synthetic Probes**
   - Probes live in `synthetic-probes/`; ensure scripts are executable (`chmod +x`).
   - `product-projection-healthcheck.sh` exercises the projection API and optionally validates sync lag using `jq`.
   - `product-sync-metric-lag.sh` queries Prometheus for the average projection lag; integrate with Grafana OnCall or PagerDuty synthetic checks.

5. **Alert Tuning**
   - Validate thresholds against staging load tests: aim for <=5 failures/min, DLQ depth <10 messages, and projection lag <2 minutes under steady load.
   - Update this README with any customised thresholds or additional alert rules added downstream.
