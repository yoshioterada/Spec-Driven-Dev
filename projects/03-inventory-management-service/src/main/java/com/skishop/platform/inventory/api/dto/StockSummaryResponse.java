package com.skishop.platform.inventory.api.dto;

import com.skishop.platform.inventory.domain.model.StockSummary;
import java.time.OffsetDateTime;
import java.util.List;

public record StockSummaryResponse(
        String sku,
        String productName,
        boolean discontinued,
        int totalAvailable,
        int totalReserved,
        OffsetDateTime snapshotTime,
        List<WarehouseStockResponse> warehouses) {

    public static StockSummaryResponse fromDomain(StockSummary summary) {
        List<WarehouseStockResponse> warehouses = summary.warehouses().stream()
                .map(WarehouseStockResponse::fromDomain)
                .toList();
        return new StockSummaryResponse(
                summary.sku(),
                summary.productName(),
                summary.discontinued(),
                summary.totalAvailable(),
                summary.totalReserved(),
                summary.snapshotTime(),
                warehouses);
    }
}
