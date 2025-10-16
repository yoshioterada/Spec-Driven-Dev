package com.skishop.platform.inventory.application;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.inventory.application.delivery.DeliveryShipmentDeliveredEvent;
import com.skishop.platform.inventory.application.returns.ReturnRmaCreatedEvent;
import com.skishop.platform.inventory.domain.event.InventoryStockReplenishmentSuggestedEvent;
import com.skishop.platform.inventory.domain.exception.ReservationNotFoundException;
import com.skishop.platform.inventory.domain.exception.ReservationStatusException;
import com.skishop.platform.inventory.infrastructure.persistence.entity.ReservationEntity;
import com.skishop.platform.inventory.infrastructure.persistence.entity.ReturnHoldEntity;
import com.skishop.platform.inventory.infrastructure.persistence.repository.ReservationRepository;
import com.skishop.platform.inventory.infrastructure.persistence.repository.ReturnHoldRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class FulfillmentEventHandler {

    private static final Logger log = LoggerFactory.getLogger(FulfillmentEventHandler.class);
    private static final String SYSTEM_ACTOR_HASH = "system-fulfillment";

    private final ReservationApplicationService reservationApplicationService;
    private final ReservationRepository reservationRepository;
    private final ReturnHoldRepository returnHoldRepository;
    private final OutboxService outboxService;
    private final MeterRegistry meterRegistry;

    public FulfillmentEventHandler(
            ReservationApplicationService reservationApplicationService,
            ReservationRepository reservationRepository,
            ReturnHoldRepository returnHoldRepository,
            OutboxService outboxService,
            MeterRegistry meterRegistry) {
        this.reservationApplicationService = reservationApplicationService;
        this.reservationRepository = reservationRepository;
        this.returnHoldRepository = returnHoldRepository;
        this.outboxService = outboxService;
        this.meterRegistry = meterRegistry;
    }

    public void handleShipmentDelivered(DeliveryShipmentDeliveredEvent event) {
        if (event == null || event.data() == null) {
            log.warn("DeliveryShipmentDeliveredEvent payload missing");
            return;
        }
        String actorHash = event.data().actorHashOptional().orElse(SYSTEM_ACTOR_HASH);
        String correlationId = defaultCorrelationId(event.correlationId(), event.id());

        for (DeliveryShipmentDeliveredEvent.DeliveredReservation deliveredReservation : event.data().reservations()) {
            String reservationId = deliveredReservation.reservationId();
            if (reservationId == null || reservationId.isBlank()) {
                continue;
            }
            Integer deliveredQuantity = deliveredReservation.deliveredQuantityOptional().orElse(null);
            try {
                reservationApplicationService.confirmReservation(new ReservationApplicationService.ConfirmReservationCommand(
                        reservationId,
                        deliveredQuantity,
                        correlationId,
                        actorHash,
                        "Shipment delivered"));
            } catch (ReservationNotFoundException | ReservationStatusException ex) {
                log.debug("Cannot confirm delivery for reservationId={}: {}", reservationId, ex.getMessage());
            }
        }
    }

    public void handleReturnCreated(ReturnRmaCreatedEvent event) {
        if (event == null || event.data() == null) {
            log.warn("ReturnRmaCreatedEvent payload missing");
            return;
        }
        String rmaId = event.data().rmaIdOptional().orElse(UlidCreator.getUlid().toString());
        // String actorHash = event.data().actorHashOptional().orElse(SYSTEM_ACTOR_HASH);
        String reason = event.data().reasonOptional().orElse("Return pending inspection");
        String correlationId = defaultCorrelationId(event.correlationId(), event.id());

        for (ReturnRmaCreatedEvent.ReturnReservation reservation : event.data().reservations()) {
            if (reservation.reservationId() == null || reservation.reservationId().isBlank()) {
                continue;
            }
            Optional<ReservationEntity> reservationEntity = reservationRepository.findById(reservation.reservationId());
            if (reservationEntity.isEmpty()) {
                log.warn("Return event references unknown reservation. reservationId={}", reservation.reservationId());
                continue;
            }
            ReservationEntity entity = reservationEntity.get();
            int quantity = reservation.quantityOptional().orElse(entity.getConfirmedQuantity());
            boolean restockEligible = reservation.restockEligibleOptional().orElse(Boolean.TRUE);
            ReturnHoldEntity hold = upsertReturnHold(rmaId, entity, quantity, restockEligible, reason);
            if (restockEligible) {
                meterRegistry
                        .counter(
                                "inventory.return.pending.count",
                                Tags.of(
                                        "sku", hold.getSku(),
                                        "warehouse", hold.getWarehouseId()))
                        .increment(quantity);
                OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
                outboxService.enqueue(
                        "Return",
                        hold.getId(),
                        "Inventory.Stock.ReplenishmentSuggested",
                        new InventoryStockReplenishmentSuggestedEvent(
                UlidCreator.getUlid().toString(),
                hold.getSku(),
                hold.getWarehouseId(),
                "returns",
                quantity,
                entity.getSafetyStockSnapshot(),
                entity.getReservedQuantity(),
                null,
                reason,
                now),
                        correlationId,
                        event.traceId());
            }
        }
    }

    private ReturnHoldEntity upsertReturnHold(
            String rmaId, ReservationEntity reservation, int quantity, boolean restockEligible, String reason) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Optional<ReturnHoldEntity> existing = returnHoldRepository.findByRmaIdAndReservationId(rmaId, reservation.getId());
        ReturnHoldEntity entity = existing.orElseGet(() -> new ReturnHoldEntity(
                UlidCreator.getUlid().toString(),
                rmaId,
                reservation.getId(),
                reservation.getSku(),
                reservation.getWarehouseId(),
                quantity,
                restockEligible,
                ReturnHoldEntity.Status.PENDING_INSPECTION,
                reason,
                now,
                now));
        if (existing.isPresent()) {
            entity.update(quantity, restockEligible, reason, now);
        }
        return returnHoldRepository.save(entity);
    }

    private String defaultCorrelationId(String correlationId, String fallback) {
        return correlationId != null && !correlationId.isBlank() ? correlationId : fallback;
    }
}
