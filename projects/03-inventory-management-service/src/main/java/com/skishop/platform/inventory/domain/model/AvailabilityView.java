package com.skishop.platform.inventory.domain.model;

import java.time.OffsetDateTime;

public record AvailabilityView(
        String sku,
        String warehouseId,
        String channel,
        int availableQuantity,
        int safetyStock,
        boolean discontinued,
        OffsetDateTime snapshotTime) {}
