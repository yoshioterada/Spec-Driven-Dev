terraform {
  required_version = ">= 1.6.0"

  required_providers {
    grafana = {
      source  = "grafana/grafana"
      version = ">= 2.7.0"
    }
    azurerm = {
      source  = "hashicorp/azurerm"
      version = ">= 3.114.0"
    }
  }
}

provider "grafana" {
  url  = var.grafana_url
  auth = {
    token = var.grafana_api_token
  }
}

provider "azurerm" {
  features {}
  subscription_id = var.azure_subscription_id
  tenant_id       = var.azure_tenant_id
}

locals {
  dashboard_json = file("${path.module}/../grafana/inventory-product-sync-phaseb.json")
}

resource "grafana_dashboard" "inventory_product_sync" {
  config_json = local.dashboard_json

  folder = var.grafana_folder
  message = "Provisioned via Terraform – Inventory product sync observability"
}

resource "azurerm_monitor_action_group" "inventory_ops" {
  count               = var.create_action_group ? 1 : 0
  name                = var.action_group_name
  resource_group_name = var.azure_resource_group
  short_name          = var.action_group_short_name

  arm_role_receiver {
    name                   = "InventoryOpsRole"
    role_id                = var.action_group_role_id
    use_common_alert_schema = true
  }

  dynamic "email_receiver" {
    for_each = var.action_group_emails
    content {
      name                    = "${replace(email_receiver.value, "@", "-")}"
      email_address           = email_receiver.value
      use_common_alert_schema = true
    }
  }
}

resource "azurerm_monitor_metric_alert" "product_sync_failures" {
  name                = "${var.name_prefix}-ProductSync-Failures"
  resource_group_name = var.azure_resource_group
  scopes              = [var.application_insights_id]
  description         = "Triggers when product sync failures spike or DLQ depth grows beyond safe limits."
  severity            = 2
  frequency           = "PT5M"
  window_size         = "PT5M"
  enabled             = true

  criteria {
    metric_namespace = "prometheus"
    metric_name      = "inventory.product.sync.failure.count"
    aggregation      = "Total"
    operator         = "GreaterThan"
    threshold        = 5
  }

  dynamic "criteria" {
    for_each = [{}]
    content {
      metric_namespace = "azure.servicebus"
      metric_name      = "deadLetterMessages"
      aggregation      = "Average"
      operator         = "GreaterThan"
      threshold        = 25

      dimension {
        name     = "EntityName"
        operator = "Include"
        values   = [var.servicebus_topic_name]
      }

      dimension {
        name     = "Endpoint"
        operator = "Include"
        values   = [var.servicebus_subscription_name]
      }
    }
  }

  action {
    action_group_id = coalesce(
      try(azurerm_monitor_action_group.inventory_ops[0].id, null),
      var.existing_action_group_id
    )
  }
}

resource "azurerm_monitor_metric_alert" "projection_lag" {
  name                = "${var.name_prefix}-Projection-Lag"
  resource_group_name = var.azure_resource_group
  scopes              = [var.application_insights_id]
  description         = "Pages when the average catalog projection lag exceeds 3 minutes."
  severity            = 3
  frequency           = "PT5M"
  window_size         = "PT15M"
  enabled             = true

  criteria {
    metric_namespace = "prometheus"
    metric_name      = "inventory.product.projection.lag.seconds"
    aggregation      = "Average"
    operator         = "GreaterThan"
    threshold        = 180
  }

  action {
    action_group_id = coalesce(
      try(azurerm_monitor_action_group.inventory_ops[0].id, null),
      var.existing_action_group_id
    )
  }
}
