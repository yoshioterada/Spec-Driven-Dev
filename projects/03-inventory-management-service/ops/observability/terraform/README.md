# Terraform Stub – Inventory Product Sync Observability

This module provisions the Grafana dashboard and Azure Monitor metric alerts introduced for the product synchronisation pipeline (Phase B).

## Prerequisites

- Terraform >= 1.6.0
- Grafana API token with `dashboards:write` scope
- Azure credentials capable of creating Monitor metric alerts (Contributor on the resource group)

## Usage

```hcl
module "inventory_product_sync_observability" {
  source = "./ops/observability/terraform"

  grafana_url          = var.grafana_url
  grafana_api_token    = var.grafana_api_token
  grafana_folder       = "Inventory"

  azure_subscription_id     = var.azure_subscription_id
  azure_tenant_id           = var.azure_tenant_id
  azure_resource_group      = "rg-ski-shop-stg"
  application_insights_id   = "/subscriptions/.../resourceGroups/rg-ski-shop-stg/providers/Microsoft.Insights/components/inventory-management-appinsights"
  servicebus_topic_name     = "inventory.catalog.v1"
  servicebus_subscription_name = "inventory-product-sync"
  name_prefix               = "INVSTG"

  # Optionally create a new action group
  create_action_group     = false
  existing_action_group_id = "/subscriptions/.../providers/Microsoft.Insights/actionGroups/sre-inventory"
}
```

Run the standard Terraform workflow:

```bash
terraform init
terraform plan
terraform apply
```

The module consumes the checked-in dashboard JSON at `../grafana/inventory-product-sync-phaseb.json` and applies the alert rules defined in `azure-monitor-alerts.json`. Adjust thresholds in Terraform if environment-specific tuning is required.
