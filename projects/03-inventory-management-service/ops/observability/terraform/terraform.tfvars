# Populate with environment-specific values before running Terraform.
# Replace placeholder strings (REPLACE_*) with actual values or pipe secrets via TF_VAR_* env vars.

grafana_url       = "https://grafana.stg.skishop.com"
grafana_api_token = "REPLACE_WITH_GRAFANA_API_TOKEN"
grafana_folder    = "Inventory"

name_prefix = "INVSTG"

azure_subscription_id    = "REPLACE_WITH_SUBSCRIPTION_ID"
azure_tenant_id          = "REPLACE_WITH_TENANT_ID"
azure_resource_group     = "rg-ski-shop-stg"
application_insights_id  = "/subscriptions/REPLACE_WITH_SUBSCRIPTION_ID/resourceGroups/rg-ski-shop-stg/providers/Microsoft.Insights/components/inventory-management-appinsights"
servicebus_topic_name        = "inventory.catalog.v1"
servicebus_subscription_name = "inventory-product-sync"

create_action_group       = false
existing_action_group_id  = "/subscriptions/REPLACE_WITH_SUBSCRIPTION_ID/resourceGroups/rg-observability/providers/Microsoft.Insights/actionGroups/sre-inventory"

# When create_action_group = true, fill these instead of existing_action_group_id.
action_group_name       = "inventory-ops-actiongroup"
action_group_short_name = "INVOPS"
action_group_role_id    = "00000000-0000-0000-0000-000000000000"
action_group_emails     = ["oncall@skishop.com"]
