package com.skishop.platform.inventory.application;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.inventory.config.InventoryReservationProperties;
import com.skishop.platform.inventory.domain.event.InventoryStockConfirmedEvent;
import com.skishop.platform.inventory.domain.event.InventoryStockReleasedEvent;
import com.skishop.platform.inventory.domain.event.InventoryStockReservedEvent;
import com.skishop.platform.inventory.domain.exception.InsufficientInventoryException;
import com.skishop.platform.inventory.domain.exception.ReservationNotFoundException;
import com.skishop.platform.inventory.domain.exception.ReservationStatusException;
import com.skishop.platform.inventory.domain.model.ReservationStatus;
import com.skishop.platform.inventory.infrastructure.persistence.entity.ReservationEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.ReservationHistoryEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.StockItemEntity;
import com.skishop.platform.inventory.infrastructure.persistence.repository.ReservationHistoryRepository;
import com.skishop.platform.inventory.infrastructure.persistence.repository.ReservationRepository;
import com.skishop.platform.inventory.infrastructure.persistence.repository.StockItemRepository;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import jakarta.transaction.Transactional;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
@Transactional
public class ReservationApplicationService {

    private final ReservationRepository reservationRepository;
    private final ReservationHistoryRepository reservationHistoryRepository;
    private final StockItemRepository stockItemRepository;
    private final OutboxService outboxService;
    private final InventoryReservationProperties reservationProperties;
    private final Tracer tracer;

    public ReservationApplicationService(
            ReservationRepository reservationRepository,
            ReservationHistoryRepository reservationHistoryRepository,
            StockItemRepository stockItemRepository,
            OutboxService outboxService,
            InventoryReservationProperties reservationProperties,
            Tracer tracer) {
        this.reservationRepository = reservationRepository;
        this.reservationHistoryRepository = reservationHistoryRepository;
        this.stockItemRepository = stockItemRepository;
        this.outboxService = outboxService;
        this.reservationProperties = reservationProperties;
        this.tracer = tracer;
    }

    public List<ReservationResult> createReservations(CreateReservationCommand command) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        int ttlSeconds = sanitizeTtl(command.ttlSeconds());
        OffsetDateTime expiresAt = now.plusSeconds(ttlSeconds);
        String traceId = currentTraceId();

        List<ReservationResult> results = new ArrayList<>();
        for (CreateReservationCommand.Line line : command.lines()) {
            StockItemEntity stockItem = lockStock(line.sku(), line.warehouseId());
            validateStockAvailability(stockItem, line.quantity());
            stockItem.reserveQuantity(line.quantity(), now);

            ReservationEntity reservation = new ReservationEntity(
                    UlidCreator.getUlid().toString(),
                    command.orderId(),
                    stockItem.getSku(),
                    stockItem.getWarehouseId(),
                    line.quantity(),
                    line.quantity(),
                    0,
                    0,
                    ReservationStatus.PENDING_CONFIRMATION,
                    expiresAt,
                    ttlSeconds,
                    stockItem.getSafetyStock(),
                    command.correlationId(),
                    traceId,
                    command.idempotencyKey(),
                    now,
                    now);
            reservationRepository.save(reservation);
            persistHistory(reservation, ReservationStatus.PENDING_CONFIRMATION, line.quantity(), command.actorHash(), now, null);

            InventoryStockReservedEvent eventPayload = new InventoryStockReservedEvent(
                    reservation.getId(),
                    reservation.getOrderId(),
                    reservation.getSku(),
                    reservation.getWarehouseId(),
                    reservation.getRequestedQuantity(),
                    ttlSeconds,
                    expiresAt,
                    now);
            outboxService.enqueue(
                    "Reservation",
                    reservation.getId(),
                    "Inventory.Stock.Reserved",
                    eventPayload,
                    command.correlationId(),
                    traceId);

            results.add(ReservationResult.fromEntity(reservation));
        }
        return results;
    }

    public ReservationResult confirmReservation(ConfirmReservationCommand command) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        ReservationEntity reservation = reservationRepository
                .findByIdForUpdate(command.reservationId())
                .orElseThrow(() -> new ReservationNotFoundException(command.reservationId()));
        validateConfirmStatus(reservation);

        int quantity = command.quantity() != null ? command.quantity() : reservation.getReservedQuantity();
        if (quantity <= 0) {
            throw new IllegalArgumentException("Confirmed quantity must be positive");
        }
        StockItemEntity stockItem = lockStock(reservation.getSku(), reservation.getWarehouseId());
        stockItem.confirmQuantity(quantity, now);
        reservation.confirm(quantity, now);
        persistHistory(reservation, reservation.getStatus(), quantity, command.actorHash(), now, command.reason());

        InventoryStockConfirmedEvent eventPayload = new InventoryStockConfirmedEvent(
                reservation.getId(),
                reservation.getOrderId(),
                reservation.getSku(),
                reservation.getWarehouseId(),
                quantity,
                now);
        outboxService.enqueue(
                "Reservation",
                reservation.getId(),
                "Inventory.Stock.Confirmed",
                eventPayload,
                command.correlationId(),
                currentTraceId());
        return ReservationResult.fromEntity(reservation);
    }

    public ReservationResult releaseReservation(ReleaseReservationCommand command) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        ReservationEntity reservation = reservationRepository
                .findByIdForUpdate(command.reservationId())
                .orElseThrow(() -> new ReservationNotFoundException(command.reservationId()));
        validateReleaseStatus(reservation);

        int quantity = command.quantity() != null ? command.quantity() : reservation.getReservedQuantity();
        if (quantity <= 0) {
            throw new IllegalArgumentException("Release quantity must be positive");
        }
        StockItemEntity stockItem = lockStock(reservation.getSku(), reservation.getWarehouseId());
        stockItem.releaseQuantity(quantity, now);
        reservation.release(quantity, now);
        persistHistory(reservation, reservation.getStatus(), quantity, command.actorHash(), now, command.reason());

        InventoryStockReleasedEvent eventPayload = new InventoryStockReleasedEvent(
                reservation.getId(),
                reservation.getOrderId(),
                reservation.getSku(),
                reservation.getWarehouseId(),
                quantity,
                command.reason(),
                now);
        outboxService.enqueue(
                "Reservation",
                reservation.getId(),
                "Inventory.Stock.Released",
                eventPayload,
                command.correlationId(),
                currentTraceId());
        return ReservationResult.fromEntity(reservation);
    }

    public ReservationResult expireReservation(ExpireReservationCommand command) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        ReservationEntity reservation = reservationRepository
                .findByIdForUpdate(command.reservationId())
                .orElseThrow(() -> new ReservationNotFoundException(command.reservationId()));
        if (reservation.getStatus() == ReservationStatus.CONFIRMED
                || reservation.getStatus() == ReservationStatus.RELEASED
                || reservation.getStatus() == ReservationStatus.EXPIRED) {
            return ReservationResult.fromEntity(reservation);
        }

        StockItemEntity stockItem = lockStock(reservation.getSku(), reservation.getWarehouseId());
        int releasedQuantity = reservation.expire(now);
        if (releasedQuantity > 0) {
            stockItem.releaseQuantity(releasedQuantity, now);
        }
        persistHistory(reservation, reservation.getStatus(), releasedQuantity, command.actorHash(), now, "Reservation expired");

        outboxService.enqueue(
                "Reservation",
                reservation.getId(),
                "Inventory.Stock.ReservationExpired",
                new com.skishop.platform.inventory.domain.event.InventoryStockReservationExpiredEvent(
                        reservation.getId(),
                        reservation.getOrderId(),
                        reservation.getSku(),
                        reservation.getWarehouseId(),
                        releasedQuantity,
                        now),
                command.correlationId(),
                currentTraceId());
        return ReservationResult.fromEntity(reservation);
    }

    @Transactional(Transactional.TxType.SUPPORTS)
    public ReservationResult getReservation(String reservationId) {
        return reservationRepository
                .findById(reservationId)
                .map(ReservationResult::fromEntity)
                .orElseThrow(() -> new ReservationNotFoundException(reservationId));
    }

    private void validateStockAvailability(StockItemEntity stockItem, int requestedQuantity) {
        if (stockItem.isDiscontinued()) {
            throw new InsufficientInventoryException(
                    stockItem.getSku(), stockItem.getWarehouseId(), "SKU is discontinued and cannot be reserved");
        }
        int projected = stockItem.getAvailableQuantity() - requestedQuantity;
        if (projected < stockItem.getSafetyStock()) {
            throw new InsufficientInventoryException(
                    stockItem.getSku(),
                    stockItem.getWarehouseId(),
                    "Insufficient available quantity respecting safety stock threshold");
        }
    }

    private StockItemEntity lockStock(String sku, String warehouseId) {
    return stockItemRepository
        .lockBySkuAndWarehouse(sku, warehouseId)
        .or(() -> stockItemRepository.findBySkuIgnoreCaseAndWarehouseIdIgnoreCase(sku, warehouseId))
        .orElseThrow(() -> new InsufficientInventoryException(sku, warehouseId, "Stock item not found"));
    }

    private void persistHistory(
            ReservationEntity reservation,
            ReservationStatus status,
            int quantity,
            String actorHash,
            OffsetDateTime now,
            String reason) {
        ReservationHistoryEntity history = new ReservationHistoryEntity(
                UlidCreator.getUlid().toString(),
                reservation,
                status,
                quantity,
                reason,
                actorHash,
                now,
                now);
        reservationHistoryRepository.save(history);
    }

    private void validateConfirmStatus(ReservationEntity reservation) {
        if (reservation.getStatus() != ReservationStatus.PENDING_CONFIRMATION
                && reservation.getStatus() != ReservationStatus.PARTIALLY_CONFIRMED) {
            throw new ReservationStatusException(
                    reservation.getId(), reservation.getStatus(), "Reservation is not pending confirmation");
        }
    }

    private void validateReleaseStatus(ReservationEntity reservation) {
        if (reservation.getStatus() == ReservationStatus.CONFIRMED
                || reservation.getStatus() == ReservationStatus.RELEASED
                || reservation.getStatus() == ReservationStatus.EXPIRED) {
            throw new ReservationStatusException(
                    reservation.getId(), reservation.getStatus(), "Reservation cannot be released in current state");
        }
    }

    private int sanitizeTtl(Integer requestedTtlSeconds) {
        int ttlSeconds = Optional.ofNullable(requestedTtlSeconds).orElse(reservationProperties.getDefaultTtlSeconds());
        ttlSeconds = Math.min(ttlSeconds, reservationProperties.getMaxTtlSeconds());
        return Math.max(ttlSeconds, reservationProperties.getDefaultTtlSeconds());
    }

    private String currentTraceId() {
        return Optional.ofNullable(tracer.currentSpan())
                .map(Span::context)
                .map(ctx -> ctx.traceId())
                .orElse(null);
    }

    public record ReservationResult(
            String id,
            String orderId,
            String sku,
            String warehouseId,
            int requestedQuantity,
            int reservedQuantity,
            int confirmedQuantity,
            int releasedQuantity,
            ReservationStatus status,
            OffsetDateTime expiresAt,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {
        static ReservationResult fromEntity(ReservationEntity entity) {
            return new ReservationResult(
                    entity.getId(),
                    entity.getOrderId(),
                    entity.getSku(),
                    entity.getWarehouseId(),
                    entity.getRequestedQuantity(),
                    entity.getReservedQuantity(),
                    entity.getConfirmedQuantity(),
                    entity.getReleasedQuantity(),
                    entity.getStatus(),
                    entity.getExpiresAt(),
                    entity.getCreatedAt(),
                    entity.getUpdatedAt());
        }
    }

    public record CreateReservationCommand(
            String orderId,
            List<Line> lines,
            Integer ttlSeconds,
            String correlationId,
            String actorHash,
            String idempotencyKey) {
        public record Line(String sku, String warehouseId, int quantity) {}
    }

    public record ConfirmReservationCommand(
            String reservationId,
            Integer quantity,
            String correlationId,
            String actorHash,
            String reason) {}

    public record ReleaseReservationCommand(
            String reservationId,
            Integer quantity,
            String correlationId,
            String actorHash,
            String reason) {}

    public record ExpireReservationCommand(String reservationId, String correlationId, String actorHash) {}
}
