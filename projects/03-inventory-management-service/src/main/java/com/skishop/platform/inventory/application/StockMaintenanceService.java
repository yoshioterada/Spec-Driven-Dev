package com.skishop.platform.inventory.application;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.inventory.domain.event.InventoryStockAdjustedEvent;
import com.skishop.platform.inventory.domain.exception.StockAdjustmentException;
import com.skishop.platform.inventory.domain.model.StockAdjustment;
import com.skishop.platform.inventory.infrastructure.persistence.entity.StockAdjustmentEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.StockAdjustmentEntity.AdjustmentType;
import com.skishop.platform.inventory.infrastructure.persistence.entity.StockItemEntity;
import com.skishop.platform.inventory.infrastructure.persistence.repository.StockAdjustmentRepository;
import com.skishop.platform.inventory.infrastructure.persistence.repository.StockItemRepository;
import com.skishop.platform.inventory.support.CacheNames;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;

@Service
@Transactional
public class StockMaintenanceService {

    private final StockItemRepository stockItemRepository;
    private final StockAdjustmentRepository stockAdjustmentRepository;
    private final OutboxService outboxService;
    private final ReplenishmentSuggestionService replenishmentSuggestionService;
    private final MeterRegistry meterRegistry;
    private final CacheManager cacheManager;
    private final Tracer tracer;

    public StockMaintenanceService(
            StockItemRepository stockItemRepository,
            StockAdjustmentRepository stockAdjustmentRepository,
            OutboxService outboxService,
            ReplenishmentSuggestionService replenishmentSuggestionService,
            MeterRegistry meterRegistry,
            CacheManager cacheManager,
            Tracer tracer) {
        this.stockItemRepository = stockItemRepository;
        this.stockAdjustmentRepository = stockAdjustmentRepository;
        this.outboxService = outboxService;
        this.replenishmentSuggestionService = replenishmentSuggestionService;
        this.meterRegistry = meterRegistry;
        this.cacheManager = cacheManager;
        this.tracer = tracer;
    }

    public StockAdjustment adjustStock(AdjustStockCommand command) {
        if (command.deltaQuantity() == 0) {
            throw new StockAdjustmentException(command.sku(), command.warehouseId(), "Adjustment delta must be non-zero");
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        StockItemEntity stockItem = stockItemRepository
                .findBySkuIgnoreCaseAndWarehouseIdIgnoreCase(command.sku(), command.warehouseId())
                .orElseThrow(() ->
                        new StockAdjustmentException(command.sku(), command.warehouseId(), "Stock item not found"));

        try {
            if (command.adjustmentType() == AdjustmentType.DAMAGED) {
                stockItem.adjustDamagedQuantity(command.deltaQuantity(), now);
            } else {
                stockItem.adjustQuantity(command.deltaQuantity(), now);
            }
        } catch (IllegalStateException ex) {
            throw new StockAdjustmentException(command.sku(), command.warehouseId(), ex.getMessage());
        }

        String adjustmentId = UlidCreator.getUlid().toString();
        StockAdjustmentEntity entity = new StockAdjustmentEntity(
                adjustmentId,
                stockItem,
                command.deltaQuantity(),
                command.adjustmentType(),
                command.reason(),
                command.actorHash(),
                command.correlationId(),
                currentTraceId(),
                now);
        stockAdjustmentRepository.save(entity);

        meterRegistry.counter(
                        "inventory.stock.adjustment.delta",
                        Tags.of("sku", stockItem.getSku(), "warehouse", stockItem.getWarehouseId()))
                .increment(Math.abs(command.deltaQuantity()));

        outboxService.enqueue(
                "Stock",
                stockItem.getId(),
                "Inventory.Stock.Adjusted",
                new InventoryStockAdjustedEvent(
                        adjustmentId,
                        stockItem.getSku(),
                        stockItem.getWarehouseId(),
                        stockItem.getChannel(),
                        command.deltaQuantity(),
                        stockItem.getAvailableQuantity(),
                        stockItem.getTotalQuantity(),
                        command.reason(),
                        command.actorHash(),
                        now),
                command.correlationId(),
                currentTraceId());

        evictCache(stockItem.getSku());
        replenishmentSuggestionService.evaluateStockItem(stockItem);

        return new StockAdjustment(
                entity.getId(),
                stockItem.getSku(),
                stockItem.getWarehouseId(),
                stockItem.getChannel(),
                entity.getDeltaQuantity(),
                mapType(entity.getAdjustmentType()),
                entity.getReason(),
                entity.getActorHash(),
                entity.getCreatedAt());
    }

    public void updateSafetyStock(UpdateSafetyStockCommand command) {
        if (command.safetyStock() < 0) {
            throw new StockAdjustmentException(command.sku(), command.warehouseId(), "Safety stock must be positive");
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        StockItemEntity stockItem = stockItemRepository
                .findBySkuIgnoreCaseAndWarehouseIdIgnoreCase(command.sku(), command.warehouseId())
                .orElseThrow(() ->
                        new StockAdjustmentException(command.sku(), command.warehouseId(), "Stock item not found"));

        stockItem.updateSafetyStock(command.safetyStock(), now);

        StockAdjustmentEntity auditEntry = new StockAdjustmentEntity(
                UlidCreator.getUlid().toString(),
                stockItem,
                0,
                AdjustmentType.SAFETY_STOCK,
                command.reason(),
                command.actorHash(),
                command.correlationId(),
                currentTraceId(),
                now);
        stockAdjustmentRepository.save(auditEntry);

        evictCache(stockItem.getSku());
        replenishmentSuggestionService.evaluateStockItem(stockItem);
    }

    private void evictCache(String sku) {
        Cache cache = cacheManager.getCache(CacheNames.INVENTORY_AVAILABILITY);
        if (cache != null) {
            cache.evict(sku.toLowerCase());
        }
    }

    private String currentTraceId() {
    return Optional.ofNullable(tracer.currentSpan())
        .map(Span::context)
        .map(TraceContext::traceId)
        .orElse(null);
    }

    private StockAdjustment.AdjustmentType mapType(AdjustmentType type) {
        return switch (type) {
            case ON_HAND -> StockAdjustment.AdjustmentType.ON_HAND;
            case SAFETY_STOCK -> StockAdjustment.AdjustmentType.SAFETY_STOCK;
            case DAMAGED -> StockAdjustment.AdjustmentType.DAMAGED;
        };
    }

    public record AdjustStockCommand(
            String sku,
            String warehouseId,
            int deltaQuantity,
            AdjustmentType adjustmentType,
            String reason,
            String actorHash,
            String correlationId) {}

    public record UpdateSafetyStockCommand(
            String sku,
            String warehouseId,
            int safetyStock,
            String reason,
            String actorHash,
            String correlationId) {}
}
