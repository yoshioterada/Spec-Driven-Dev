package com.skishop.platform.inventory.application.catalog;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.OffsetDateTime;
import java.util.List;

public record CatalogProductPublishedEvent(
        String id,
        String type,
        @JsonProperty("occurred_at") OffsetDateTime occurredAt,
        String producer,
        @JsonProperty("schema_version") String schemaVersion,
        @JsonProperty("correlation_id") String correlationId,
        @JsonProperty("trace_id") String traceId,
        Data data) {

    public record Data(
            @JsonProperty("product_id") String productId,
            String sku,
            @JsonProperty("display_name") String displayName,
            String channel,
            Boolean discontinued,
            @JsonProperty("default_safety_stock") Integer defaultSafetyStock,
            List<Warehouse> warehouses,
            BundleDefinition bundle) {}

    public record Warehouse(
            @JsonProperty("warehouse_id") String warehouseId,
            @JsonProperty("on_hand") Integer onHand,
            @JsonProperty("safety_stock") Integer safetyStock,
            @JsonProperty("damaged_quantity") Integer damagedQuantity) {}

    public record BundleDefinition(
            @JsonProperty("bundle_sku") String bundleSku,
            @JsonProperty("display_name") String displayName,
            List<BundleComponent> components) {}

    public record BundleComponent(
            @JsonProperty("component_sku") String componentSku,
            int quantity) {}
}
