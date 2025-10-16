package com.skishop.platform.sales.infrastructure.messaging.consumer;

import com.skishop.platform.sales.application.service.ShipmentPlanningService;
import com.skishop.platform.sales.domain.event.ShipmentCreatedEvent;
import com.skishop.platform.sales.domain.event.ShipmentDeliveredEvent;
import com.skishop.platform.sales.domain.model.OrderShipment;
import com.skishop.platform.sales.domain.model.ShipmentPackage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumes delivery events from Azure Service Bus.
 * In Phase 3, this is a stub implementation.
 * Full Service Bus integration will be added when infrastructure is available.
 */
@Component
public class DeliveryEventConsumer {
    
    private static final Logger log = LoggerFactory.getLogger(DeliveryEventConsumer.class);
    
    private final ShipmentPlanningService shipmentPlanningService;
    
    public DeliveryEventConsumer(ShipmentPlanningService shipmentPlanningService) {
        this.shipmentPlanningService = shipmentPlanningService;
    }
    
    /**
     * Process shipment created event.
     * This would be annotated with @ServiceBusListener in production.
     */
    @Transactional
    public void handleShipmentCreated(ShipmentCreatedEvent event) {
        log.info("Processing ShipmentCreated event for order: {}, shipment: {}", 
                 event.orderId(), event.shipmentId());
        
        OrderShipment shipment = shipmentPlanningService.createShipment(
            event.orderId(),
            event.shipmentId(),
            event.warehouseId()
        );
        
        // Add packages to shipment
        for (ShipmentCreatedEvent.PackageInfo pkg : event.packages()) {
            ShipmentPackage shipmentPackage = new ShipmentPackage(
                pkg.orderLineId(),
                pkg.quantity(),
                pkg.packageNumber()
            );
            shipment.addPackage(shipmentPackage);
        }
        
        log.info("Shipment {} created successfully for order {}", event.shipmentId(), event.orderId());
    }
    
    /**
     * Process shipment delivered event.
     * This would be annotated with @ServiceBusListener in production.
     */
    @Transactional
    public void handleShipmentDelivered(ShipmentDeliveredEvent event) {
        log.info("Processing ShipmentDelivered event for shipment: {}", event.shipmentId());
        
        shipmentPlanningService.markShipmentDelivered(
            event.shipmentId(),
            event.deliveryTimestamp()
        );
        
        log.info("Shipment {} marked as delivered", event.shipmentId());
    }
}
