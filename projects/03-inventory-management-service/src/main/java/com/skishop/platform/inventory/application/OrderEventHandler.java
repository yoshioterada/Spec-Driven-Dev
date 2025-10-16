package com.skishop.platform.inventory.application;

import com.skishop.platform.inventory.application.order.OrderCanceledEvent;
import com.skishop.platform.inventory.application.order.OrderCreatedEvent;
import com.skishop.platform.inventory.application.order.OrderShipmentPartiallyFulfilledEvent;
import com.skishop.platform.inventory.domain.event.InventoryStockReservationRejectedEvent;
import com.skishop.platform.inventory.domain.exception.InsufficientInventoryException;
import com.skishop.platform.inventory.domain.exception.ReservationNotFoundException;
import com.skishop.platform.inventory.domain.exception.ReservationStatusException;
import com.skishop.platform.inventory.infrastructure.persistence.entity.ReservationEntity;
import com.skishop.platform.inventory.infrastructure.persistence.repository.ReservationRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderEventHandler {

    private static final Logger log = LoggerFactory.getLogger(OrderEventHandler.class);
    private static final String SYSTEM_ACTOR_HASH = "system-order";

    private final ReservationApplicationService reservationApplicationService;
    private final ReservationRepository reservationRepository;
    private final OutboxService outboxService;
    private final MeterRegistry meterRegistry;
    private final TransactionTemplate transactionTemplate;

    public OrderEventHandler(
            ReservationApplicationService reservationApplicationService,
            ReservationRepository reservationRepository,
            OutboxService outboxService,
            MeterRegistry meterRegistry,
            TransactionTemplate transactionTemplate) {
        this.reservationApplicationService = reservationApplicationService;
        this.reservationRepository = reservationRepository;
        this.outboxService = outboxService;
        this.meterRegistry = meterRegistry;
        this.transactionTemplate = transactionTemplate;
    }

    public void handleOrderCreated(OrderCreatedEvent event) {
        if (event == null || event.data() == null) {
            log.warn("Received OrderCreatedEvent with missing payload");
            return;
        }
        String orderId = event.data().orderIdOptional().orElse(null);
        if (isBlank(orderId)) {
            log.warn("OrderCreatedEvent missing orderId. eventId={}", event.id());
            return;
        }

        List<OrderCreatedEvent.Line> lines = event.data().lines();
        if (lines.isEmpty()) {
            log.info("OrderCreatedEvent contains no reservation lines. orderId={}", orderId);
            return;
        }

    String idempotencyKey = event.data()
        .idempotencyKeyOptional()
                .filter(value -> !isBlank(value))
                .orElse("order-created:" + orderId);
        if (reservationRepository.existsByIdempotencyKey(idempotencyKey)) {
            log.debug("Skipping duplicate order reservation request. orderId={} idempotencyKey={}", orderId, idempotencyKey);
            return;
        }

        try {
            transactionTemplate.executeWithoutResult(status -> reservationApplicationService.createReservations(
                    new ReservationApplicationService.CreateReservationCommand(
                            orderId,
                            lines.stream()
                                    .map(line -> new ReservationApplicationService.CreateReservationCommand.Line(
                                            line.sku(),
                                            line.warehouseId(),
                                            line.quantity()))
                                    .collect(Collectors.toList()),
                            event.data().ttlSecondsOptional().orElse(null),
                            defaultCorrelationId(event.correlationId(), event.id()),
                            event.data().actorHashOptional().orElse(SYSTEM_ACTOR_HASH),
                            idempotencyKey)));
        } catch (InsufficientInventoryException ex) {
            log.warn(
                    "Insufficient inventory for order line. orderId={} sku={} warehouse={}: {}",
                    orderId,
                    ex.getSku(),
                    ex.getWarehouseId(),
                    ex.getMessage());
            meterRegistry
                    .counter(
                            "inventory.reservation.rejected.count",
                            Tags.of("sku", safeTagValue(ex.getSku()), "warehouse", safeTagValue(ex.getWarehouseId())))
                    .increment();
            outboxService.enqueue(
                    "Reservation",
                    orderId,
                    "Inventory.Stock.ReservationRejected",
                    new InventoryStockReservationRejectedEvent(
                            orderId,
                            ex.getSku(),
                            ex.getWarehouseId(),
                            ex.getMessage(),
                            OffsetDateTime.now(ZoneOffset.UTC)),
                    defaultCorrelationId(event.correlationId(), event.id()),
                    event.traceId());
        }
    }

    public void handleOrderCanceled(OrderCanceledEvent event) {
        if (event == null || event.data() == null) {
            log.warn("Received OrderCanceledEvent with missing payload");
            return;
        }
        List<String> reservationIds = event.data().reservationIds();
        String actorHash = event.data().actorHashOptional().orElse(SYSTEM_ACTOR_HASH);
        String correlationId = defaultCorrelationId(event.correlationId(), event.id());
        String reason = event.data().reasonOptional().orElse("Order canceled");

        if (reservationIds.isEmpty() && event.data().orderIdOptional().isPresent()) {
            reservationIds = reservationRepository
                    .findByOrderIdAndStatusIn(
                            event.data().orderIdOptional().get(),
                            List.of(
                                    com.skishop.platform.inventory.domain.model.ReservationStatus.PENDING_CONFIRMATION,
                                    com.skishop.platform.inventory.domain.model.ReservationStatus.PARTIALLY_CONFIRMED,
                                    com.skishop.platform.inventory.domain.model.ReservationStatus.PARTIALLY_RELEASED))
                    .stream()
                    .map(ReservationEntity::getId)
                    .toList();
        }

        if (reservationIds.isEmpty()) {
            log.info(
                    "No reservations to release for canceled order. orderId={}",
                    event.data().orderIdOptional().orElse("unknown"));
            return;
        }

        for (String reservationId : reservationIds) {
            try {
                reservationApplicationService.releaseReservation(new ReservationApplicationService.ReleaseReservationCommand(
                        reservationId,
                        null,
                        correlationId,
                        actorHash,
                        reason));
            } catch (ReservationNotFoundException ex) {
                log.warn("Reservation not found during cancellation. reservationId={}", reservationId);
            } catch (ReservationStatusException ex) {
                log.debug("Reservation cannot be released due to status. reservationId={} statusException={}", reservationId, ex.getMessage());
            }
        }
    }

    public void handleOrderShipmentPartiallyFulfilled(OrderShipmentPartiallyFulfilledEvent event) {
        if (event == null || event.data() == null) {
            log.warn("Received OrderShipmentPartiallyFulfilled event with missing payload");
            return;
        }

        String actorHash = event.data().actorHashOptional().orElse(SYSTEM_ACTOR_HASH);
        String correlationId = defaultCorrelationId(event.correlationId(), event.id());

        for (OrderShipmentPartiallyFulfilledEvent.ShipmentReservation shipmentReservation : event.data().reservations()) {
            String reservationId = shipmentReservation.reservationId();
            if (isBlank(reservationId)) {
                continue;
            }
            Integer shippedQuantity = shipmentReservation.shippedQuantityOptional().orElse(null);
            try {
                reservationApplicationService.confirmReservation(new ReservationApplicationService.ConfirmReservationCommand(
                        reservationId,
                        shippedQuantity,
                        correlationId,
                        actorHash,
                        "Shipment partially fulfilled"));
            } catch (ReservationNotFoundException | ReservationStatusException ex) {
                log.warn("Failed to confirm shipment for reservationId={}: {}", reservationId, ex.getMessage());
            }
        }
    }

    private String defaultCorrelationId(String correlationId, String fallback) {
        return !isBlank(correlationId) ? correlationId : fallback;
    }

    private String safeTagValue(String value) {
        return !isBlank(value) ? value : "unknown";
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
