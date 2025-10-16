package com.skishop.platform.inventory.api.dto;

import com.skishop.platform.inventory.domain.model.WarehouseStock;
import java.time.OffsetDateTime;

public record WarehouseStockResponse(
        String warehouseId,
        int availableQuantity,
        int totalQuantity,
        int reservedQuantity,
        boolean discontinued,
        OffsetDateTime updatedAt) {

    public static WarehouseStockResponse fromDomain(WarehouseStock warehouseStock) {
        return new WarehouseStockResponse(
                warehouseStock.warehouseId(),
                warehouseStock.availableQuantity(),
                warehouseStock.totalQuantity(),
                warehouseStock.reservedQuantity(),
                warehouseStock.discontinued(),
                warehouseStock.updatedAt());
    }
}
