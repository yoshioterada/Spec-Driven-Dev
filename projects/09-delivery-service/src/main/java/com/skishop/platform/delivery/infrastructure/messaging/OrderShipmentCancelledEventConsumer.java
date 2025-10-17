package com.skishop.platform.delivery.infrastructure.messaging;

import com.skishop.platform.delivery.application.command.ShipmentApplicationService;
import com.skishop.platform.delivery.application.pickup.PickupApplicationService;
import com.skishop.platform.delivery.domain.enums.ShipmentStatus;
import com.skishop.platform.delivery.domain.repository.ConsumedEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Event consumer for Order.Shipment.Cancelled events.
 * Handles order cancellation and related cleanup.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "delivery.consumers.order.enabled", havingValue = "true", matchIfMissing = true)
public class OrderShipmentCancelledEventConsumer extends EventConsumerBase {
    
    private final ShipmentApplicationService shipmentApplicationService;
    private final PickupApplicationService pickupApplicationService;
    
    public OrderShipmentCancelledEventConsumer(
            ConsumedEventRepository consumedEventRepository,
            ShipmentApplicationService shipmentApplicationService,
            PickupApplicationService pickupApplicationService) {
        super(consumedEventRepository);
        this.shipmentApplicationService = shipmentApplicationService;
        this.pickupApplicationService = pickupApplicationService;
    }
    
    /**
     * Handle Order.Shipment.Cancelled event.
     * This event indicates that an order has been cancelled and shipment must be cancelled.
     * 
     * @param eventId The unique event ID
     * @param orderId The cancelled order ID
     * @param shipmentId The shipment ID to cancel
     * @param reason The cancellation reason
     * @param correlationId Optional correlation ID for tracing
     */
    public void handleOrderShipmentCancelled(String eventId, String orderId, String shipmentId, String reason, String correlationId) {
        processEventIdempotently(eventId, "Order.Shipment.Cancelled", correlationId, () -> {
            log.info("Processing order shipment cancelled event: orderId={}, shipmentId={}, reason={}", 
                orderId, shipmentId, reason);
            
            try {
                // Update shipment status to CANCELLED
                shipmentApplicationService.updateShipmentStatus(
                    shipmentId,
                    ShipmentStatus.CANCELLED
                );
                
                // Cancel pickup reservation if exists
                try {
                    var pickup = pickupApplicationService.getPickupByShipmentId(shipmentId);
                    if (pickup != null) {
                        pickupApplicationService.cancelPickup(pickup.getId());
                        log.info("Cancelled pickup for shipment: shipmentId={}, pickupId={}", 
                            shipmentId, pickup.getId());
                    }
                } catch (Exception e) {
                    log.warn("Failed to cancel pickup for shipment: shipmentId={}", shipmentId, e);
                    // Continue processing even if pickup cancellation fails
                }
                
                log.info("Successfully cancelled shipment: shipmentId={}, orderId={}", shipmentId, orderId);
            } catch (Exception e) {
                log.error("Failed to process order shipment cancelled event: orderId={}, shipmentId={}", 
                    orderId, shipmentId, e);
                throw e;
            }
        });
    }
}
