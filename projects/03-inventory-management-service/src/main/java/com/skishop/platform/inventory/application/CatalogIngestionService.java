package com.skishop.platform.inventory.application;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.inventory.application.BundleService.BundleUpsertCommand;
import com.skishop.platform.inventory.application.BundleService.BundleUpsertCommand.Component;
import com.skishop.platform.inventory.application.catalog.CatalogProductPublishedEvent;
import com.skishop.platform.inventory.application.catalog.CatalogProductUpdatedEvent;
import com.skishop.platform.inventory.domain.exception.BundleValidationException;
import com.skishop.platform.inventory.infrastructure.persistence.entity.StockItemEntity;
import com.skishop.platform.inventory.infrastructure.persistence.repository.StockItemRepository;
import com.skishop.platform.inventory.support.CacheNames;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;

@Service
@Transactional
public class CatalogIngestionService {

    private final StockItemRepository stockItemRepository;
    private final BundleService bundleService;
    private final ReplenishmentSuggestionService replenishmentSuggestionService;
    private final CacheManager cacheManager;

    public CatalogIngestionService(
            StockItemRepository stockItemRepository,
            BundleService bundleService,
            ReplenishmentSuggestionService replenishmentSuggestionService,
            CacheManager cacheManager) {
        this.stockItemRepository = stockItemRepository;
        this.bundleService = bundleService;
        this.replenishmentSuggestionService = replenishmentSuggestionService;
        this.cacheManager = cacheManager;
    }

    public void ingestPublished(CatalogProductPublishedEvent event) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        event.data().warehouses().forEach(warehouse -> upsertStockItem(
                event.data().sku(),
                event.data().displayName(),
                warehouse.warehouseId(),
                event.data().channel(),
                warehouse.onHand(),
        Optional.ofNullable(warehouse.safetyStock()).orElse(event.data().defaultSafetyStock()),
                warehouse.damagedQuantity(),
                Optional.ofNullable(event.data().discontinued()).orElse(false),
                now));
        evictCache(event.data().sku());
    if (event.data().bundle() != null) {
        var components = Optional.ofNullable(event.data().bundle().components()).orElse(List.of());
            applyBundle(
                    event.data().bundle().bundleSku(),
                    event.data().bundle().displayName(),
            components.stream()
                            .map(component -> new ComponentPayload(component.componentSku(), component.quantity()))
                            .toList());
        }
    }

    public void ingestUpdated(CatalogProductUpdatedEvent event) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        event.data().warehouses().forEach(warehouse -> {
            StockItemEntity stockItem = stockItemRepository
                    .findBySkuIgnoreCaseAndWarehouseIdIgnoreCase(event.data().sku(), warehouse.warehouseId())
                    .orElse(null);
            if (stockItem == null) {
                upsertStockItem(
                        event.data().sku(),
                        Optional.ofNullable(event.data().displayName()).orElse(event.data().sku()),
                        warehouse.warehouseId(),
                        event.data().channel(),
                        warehouse.onHand(),
                        warehouse.safetyStock(),
                        warehouse.damagedQuantity(),
                        Optional.ofNullable(event.data().discontinued()).orElse(false),
                        now);
            } else {
                stockItem.applyCatalogUpdate(
                        Optional.ofNullable(event.data().displayName()).orElse(stockItem.getProductName()),
                        Optional.ofNullable(event.data().discontinued()).orElse(stockItem.isDiscontinued()),
            Optional.ofNullable(warehouse.safetyStock()).orElse(stockItem.getSafetyStock()),
                        now);
                replenishmentSuggestionService.evaluateStockItem(stockItem);
            }
        });
        evictCache(event.data().sku());
    if (event.data().bundle() != null) {
        var components = Optional.ofNullable(event.data().bundle().components()).orElse(List.of());
            applyBundle(
                    event.data().bundle().bundleSku(),
                    event.data().bundle().displayName(),
            components.stream()
                            .map(component -> new ComponentPayload(component.componentSku(), component.quantity()))
                            .toList());
        }
    }

    private void upsertStockItem(
            String sku,
            String productName,
            String warehouseId,
            String channel,
            Integer onHand,
            Integer safetyStock,
            Integer damagedQuantity,
            boolean discontinued,
            OffsetDateTime timestamp) {
        StockItemEntity stockItem = stockItemRepository
                .findBySkuIgnoreCaseAndWarehouseIdIgnoreCase(sku, warehouseId)
                .orElse(null);
        if (stockItem == null) {
            int onHandQuantity = Optional.ofNullable(onHand).orElse(0);
            int reservedQuantity = 0;
            int safety = Optional.ofNullable(safetyStock).orElse(0);
            stockItem = new StockItemEntity(
                    UlidCreator.getUlid().toString(),
                    sku,
                    productName,
                    warehouseId,
                    onHandQuantity,
                    onHandQuantity,
                    reservedQuantity,
                    safety,
                    Optional.ofNullable(damagedQuantity).orElse(0),
                    discontinued,
                    Optional.ofNullable(channel).orElse("ONLINE"),
                    timestamp,
                    timestamp);
            stockItemRepository.save(stockItem);
        } else {
            stockItem.applyCatalogUpdate(productName, discontinued, Optional.ofNullable(safetyStock).orElse(stockItem.getSafetyStock()), timestamp);
        }
        replenishmentSuggestionService.evaluateStockItem(stockItem);
    }

    private void applyBundle(String bundleSku, String displayName, List<ComponentPayload> components) {
        if (components.isEmpty()) {
            throw new BundleValidationException("Bundle definition missing components");
        }
        bundleService.upsertBundle(new BundleUpsertCommand(
                bundleSku,
                displayName,
                true,
                components.stream()
                        .map(component -> new Component(component.componentSku(), component.quantity()))
                        .toList()));
    }

    private void evictCache(String sku) {
        Cache cache = cacheManager.getCache(CacheNames.INVENTORY_AVAILABILITY);
        if (cache != null) {
            cache.evict(sku.toLowerCase());
        }
    }

    private record ComponentPayload(String componentSku, int quantity) {}
}
