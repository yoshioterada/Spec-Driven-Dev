package com.skishop.platform.inventory.domain.model;

import java.time.OffsetDateTime;

public record WarehouseStock(
        String warehouseId,
        int availableQuantity,
        int totalQuantity,
        int reservedQuantity,
        boolean discontinued,
        OffsetDateTime updatedAt) {}
