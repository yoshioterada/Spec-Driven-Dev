output "grafana_dashboard_uid" {
  description = "UID of the provisioned Grafana dashboard"
  value       = grafana_dashboard.inventory_product_sync.uid
}

output "product_sync_failure_alert_id" {
  description = "Resource ID of the product sync failure metric alert"
  value       = azurerm_monitor_metric_alert.product_sync_failures.id
}

output "projection_lag_alert_id" {
  description = "Resource ID of the projection lag metric alert"
  value       = azurerm_monitor_metric_alert.projection_lag.id
}
