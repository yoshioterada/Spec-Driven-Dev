package com.skishop.platform.inventory.application;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.inventory.config.InventoryReplenishmentProperties;
import com.skishop.platform.inventory.domain.event.InventoryStockReplenishmentSuggestedEvent;
import com.skishop.platform.inventory.domain.model.ReplenishmentSuggestion;
import com.skishop.platform.inventory.infrastructure.persistence.entity.ReplenishmentSuggestionEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.ReplenishmentSuggestionEntity.Status;
import com.skishop.platform.inventory.infrastructure.persistence.entity.StockItemEntity;
import com.skishop.platform.inventory.infrastructure.persistence.repository.ReplenishmentSuggestionRepository;
import com.skishop.platform.inventory.infrastructure.persistence.repository.StockItemRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

@Service
@Transactional
public class ReplenishmentSuggestionService {

    private final StockItemRepository stockItemRepository;
    private final ReplenishmentSuggestionRepository replenishmentSuggestionRepository;
    private final OutboxService outboxService;
    private final InventoryReplenishmentProperties properties;
    private final MeterRegistry meterRegistry;
    private final Tracer tracer;

    public ReplenishmentSuggestionService(
            StockItemRepository stockItemRepository,
            ReplenishmentSuggestionRepository replenishmentSuggestionRepository,
            OutboxService outboxService,
            InventoryReplenishmentProperties properties,
            MeterRegistry meterRegistry,
            Tracer tracer) {
        this.stockItemRepository = stockItemRepository;
        this.replenishmentSuggestionRepository = replenishmentSuggestionRepository;
        this.outboxService = outboxService;
        this.properties = properties;
        this.meterRegistry = meterRegistry;
        this.tracer = tracer;
    }

    public void evaluateStockItem(StockItemEntity stockItem) {
        int safetyStock = stockItem.getSafetyStock();
        int available = stockItem.getAvailableQuantity();
        int shortfall = safetyStock - available;
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

        Optional<ReplenishmentSuggestionEntity> openSuggestion = replenishmentSuggestionRepository
                .findBySkuIgnoreCaseAndWarehouseIdIgnoreCaseAndStatus(
                        stockItem.getSku(), stockItem.getWarehouseId(), Status.OPEN);

        if (shortfall > 0) {
            int suggestedQuantity = Math.max(shortfall, 0);
            ReplenishmentSuggestionEntity entity = openSuggestion.orElseGet(() -> new ReplenishmentSuggestionEntity(
                    UlidCreator.getUlid().toString(),
                    stockItem.getSku(),
                    stockItem.getWarehouseId(),
                    stockItem.getChannel(),
                    suggestedQuantity,
                    safetyStock,
                    available,
                    Status.OPEN,
                    "Available quantity below safety stock threshold",
                    properties.getDefaultLeadTimeDays(),
                    null,
                    currentTraceId(),
                    now,
                    now));
            if (openSuggestion.isPresent()) {
                entity.updateSuggestedQuantity(
                        suggestedQuantity,
                        safetyStock,
                        available,
                        "Available quantity below safety stock threshold",
                        now);
            }
            replenishmentSuggestionRepository.save(entity);

            meterRegistry.counter(
                            "inventory.stock.replenishment.suggested",
                            Tags.of("sku", stockItem.getSku(), "warehouse", stockItem.getWarehouseId()))
                    .increment();

            outboxService.enqueue(
                    "Stock",
                    stockItem.getId(),
                    "Inventory.Stock.ReplenishmentSuggested",
                    new InventoryStockReplenishmentSuggestedEvent(
                            entity.getId(),
                            stockItem.getSku(),
                            stockItem.getWarehouseId(),
                            stockItem.getChannel(),
                            entity.getSuggestedQuantity(),
                            entity.getSafetyStock(),
                            entity.getAvailableQuantity(),
                            entity.getLeadTimeDays(),
                            entity.getReason(),
                            now),
                    entity.getCorrelationId(),
                    currentTraceId());
        } else if (openSuggestion.isPresent()) {
            ReplenishmentSuggestionEntity entity = openSuggestion.get();
            entity.markResolved(now);
            replenishmentSuggestionRepository.save(entity);
        }
    }

    public void evaluateAll() {
        if (!properties.isEnabled()) {
            return;
        }
        stockItemRepository.findAll().forEach(this::evaluateStockItem);
    }

    public Page<ReplenishmentSuggestion> findSuggestions(SuggestionQuery query, Pageable pageable) {
        Page<ReplenishmentSuggestionEntity> page;
        if (query.status() != null && query.warehouseId() != null) {
            page = replenishmentSuggestionRepository.findByWarehouseIdIgnoreCaseAndStatus(
                    query.warehouseId(), mapStatus(query.status()), pageable);
        } else if (query.status() != null) {
            page = replenishmentSuggestionRepository.findByStatus(mapStatus(query.status()), pageable);
        } else if (query.warehouseId() != null) {
            page = replenishmentSuggestionRepository.findByWarehouseIdIgnoreCase(query.warehouseId(), pageable);
        } else {
            page = replenishmentSuggestionRepository.findAll(pageable);
        }
        return new PageImpl<>(
                page.getContent().stream().map(this::toDomain).toList(),
                pageable,
                page.getTotalElements());
    }

    private ReplenishmentSuggestion toDomain(ReplenishmentSuggestionEntity entity) {
        return new ReplenishmentSuggestion(
                entity.getId(),
                entity.getSku(),
                entity.getWarehouseId(),
                entity.getChannel(),
                entity.getSuggestedQuantity(),
                entity.getSafetyStock(),
                entity.getAvailableQuantity(),
                mapStatus(entity.getStatus()),
                entity.getReason(),
                entity.getLeadTimeDays(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }

    private ReplenishmentSuggestion.Status mapStatus(Status status) {
        return switch (status) {
            case OPEN -> ReplenishmentSuggestion.Status.OPEN;
            case RESOLVED -> ReplenishmentSuggestion.Status.RESOLVED;
        };
    }

    private Status mapStatus(ReplenishmentSuggestion.Status status) {
        return switch (status) {
            case OPEN -> Status.OPEN;
            case RESOLVED -> Status.RESOLVED;
        };
    }

    private String currentTraceId() {
    return Optional.ofNullable(tracer.currentSpan())
        .map(Span::context)
        .map(TraceContext::traceId)
        .orElse(null);
    }

    public record SuggestionQuery(String warehouseId, ReplenishmentSuggestion.Status status) {}
}
