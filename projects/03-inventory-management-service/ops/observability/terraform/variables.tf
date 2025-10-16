variable "grafana_url" {
  description = "Base URL of the Grafana instance"
  type        = string
}

variable "grafana_api_token" {
  description = "API token with dashboard:write scope"
  type        = string
  sensitive   = true
}

variable "grafana_folder" {
  description = "Name of the Grafana folder to store dashboards"
  type        = string
  default     = "Inventory"
}

variable "azure_subscription_id" {
  description = "Azure subscription ID"
  type        = string
}

variable "azure_tenant_id" {
  description = "Azure tenant ID"
  type        = string
}

variable "azure_resource_group" {
  description = "Resource group containing Application Insights"
  type        = string
}

variable "application_insights_id" {
  description = "Resource ID of the Application Insights component"
  type        = string
}

variable "servicebus_topic_name" {
  description = "Service Bus topic hosting catalog events"
  type        = string
}

variable "servicebus_subscription_name" {
  description = "Service Bus subscription processing catalog events"
  type        = string
}

variable "name_prefix" {
  description = "Prefix applied to alert resource names"
  type        = string
  default     = "INV"
}

variable "create_action_group" {
  description = "Set true to create a dedicated action group; otherwise provide existing_action_group_id"
  type        = bool
  default     = false
}

variable "action_group_name" {
  description = "Name of the new action group (when create_action_group = true)"
  type        = string
  default     = "inventory-ops-actiongroup"
}

variable "action_group_short_name" {
  description = "Short name for the action group"
  type        = string
  default     = "INVOPS"
}

variable "action_group_role_id" {
  description = "Azure role definition ID granted to the action group receiver"
  type        = string
  default     = "00000000-0000-0000-0000-000000000000"
}

variable "action_group_emails" {
  description = "List of email recipients for the action group"
  type        = list(string)
  default     = []
}

variable "existing_action_group_id" {
  description = "Resource ID of an existing action group used when create_action_group = false"
  type        = string
  default     = null
}
