package com.skishop.platform.inventory.application;

import com.skishop.platform.inventory.domain.model.AvailabilityView;
import com.skishop.platform.inventory.domain.model.StockSummary;
import com.skishop.platform.inventory.domain.model.WarehouseStock;
import com.skishop.platform.inventory.infrastructure.persistence.entity.StockItemEntity;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public final class StockMapper {

    private StockMapper() {}

    public static StockSummary toStockSummary(String sku, List<StockItemEntity> stockItems) {
        if (stockItems.isEmpty()) {
            return new StockSummary(sku, null, false, 0, 0, OffsetDateTime.now(), List.of());
        }

        Map<String, List<StockItemEntity>> byWarehouse =
                stockItems.stream().collect(Collectors.groupingBy(StockItemEntity::getWarehouseId));

        List<WarehouseStock> warehouses = byWarehouse.values().stream()
                .map(items -> {
                    StockItemEntity latest = items.stream()
                            .max((left, right) -> left.getUpdatedAt().compareTo(right.getUpdatedAt()))
                            .orElseThrow();
                    return new WarehouseStock(
                            latest.getWarehouseId(),
                            latest.getAvailableQuantity(),
                            latest.getTotalQuantity(),
                            latest.getReservedQuantity(),
                            latest.isDiscontinued(),
                            latest.getUpdatedAt());
                })
                .sorted((left, right) -> left.warehouseId().compareTo(right.warehouseId()))
                .toList();

        int totalAvailable = stockItems.stream().mapToInt(StockItemEntity::getAvailableQuantity).sum();
        int totalReserved = stockItems.stream().mapToInt(StockItemEntity::getReservedQuantity).sum();
        StockItemEntity representative = stockItems.getFirst();

        OffsetDateTime snapshotTime = stockItems.stream()
                .map(StockItemEntity::getUpdatedAt)
                .max(OffsetDateTime::compareTo)
                .orElse(OffsetDateTime.now());

        return new StockSummary(
                sku,
                representative.getProductName(),
                representative.isDiscontinued(),
                totalAvailable,
                totalReserved,
                snapshotTime,
                warehouses);
    }

    public static AvailabilityView toAvailabilityView(StockItemEntity entity) {
        return new AvailabilityView(
                entity.getSku(),
                entity.getWarehouseId(),
                entity.getChannel(),
                entity.getAvailableQuantity(),
                entity.getSafetyStock(),
                entity.isDiscontinued(),
                entity.getUpdatedAt());
    }
}
