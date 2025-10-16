package com.skishop.platform.inventory.domain.model;

import java.time.OffsetDateTime;
import java.util.List;

public record StockSummary(
        String sku,
        String productName,
        boolean discontinued,
        int totalAvailable,
        int totalReserved,
        OffsetDateTime snapshotTime,
        List<WarehouseStock> warehouses) {}
