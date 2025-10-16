package com.skishop.platform.sales.application.service;

import com.skishop.platform.sales.domain.model.*;
import com.skishop.platform.sales.infrastructure.persistence.OrderShipmentRepository;
import com.skishop.platform.sales.infrastructure.persistence.OrderHistoryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.List;

/**
 * Application service for shipment planning and tracking.
 * Handles shipment creation, status updates, and partial fulfillment workflows.
 */
@Service
public class ShipmentPlanningService {
    
    private static final Logger log = LoggerFactory.getLogger(ShipmentPlanningService.class);
    
    private final OrderShipmentRepository shipmentRepository;
    private final OrderHistoryRepository historyRepository;
    
    public ShipmentPlanningService(OrderShipmentRepository shipmentRepository,
                                  OrderHistoryRepository historyRepository) {
        this.shipmentRepository = shipmentRepository;
        this.historyRepository = historyRepository;
    }
    
    /**
     * Create a new shipment for an order.
     */
    @Transactional
    public OrderShipment createShipment(String orderId, String shipmentId, String warehouseId) {
        log.info("Creating shipment {} for order {} from warehouse {}", shipmentId, orderId, warehouseId);
        
        OrderShipment shipment = new OrderShipment(orderId, shipmentId, warehouseId);
        OrderShipment saved = shipmentRepository.save(shipment);
        
        // Record history
        OrderHistory history = new OrderHistory(
            orderId,
            "ShipmentCreated",
            null,
            ShipmentStatus.PENDING.toString(),
            "system"
        );
        history.addMetadata("shipmentId", shipmentId);
        history.addMetadata("warehouseId", warehouseId);
        historyRepository.save(history);
        
        log.info("Shipment {} created successfully", shipmentId);
        return saved;
    }
    
    /**
     * Mark shipment as shipped with carrier and tracking information.
     */
    @Transactional
    public void markShipmentShipped(String shipmentId, String carrier, String trackingNumber) {
        log.info("Marking shipment {} as shipped with carrier {} and tracking {}", 
                 shipmentId, carrier, trackingNumber);
        
        OrderShipment shipment = shipmentRepository.findByShipmentId(shipmentId)
            .orElseThrow(() -> new IllegalArgumentException("Shipment not found: " + shipmentId));
        
        ZonedDateTime now = ZonedDateTime.now();
        shipment.markShipped(carrier, trackingNumber, now);
        shipmentRepository.save(shipment);
        
        // Record history
        OrderHistory history = new OrderHistory(
            shipment.getOrderId(),
            "ShipmentShipped",
            ShipmentStatus.PENDING.toString(),
            ShipmentStatus.SHIPPED.toString(),
            "system"
        );
        history.addMetadata("shipmentId", shipmentId);
        history.addMetadata("carrier", carrier);
        history.addMetadata("trackingNumber", trackingNumber);
        historyRepository.save(history);
        
        log.info("Shipment {} marked as shipped", shipmentId);
    }
    
    /**
     * Mark shipment as delivered.
     */
    @Transactional
    public void markShipmentDelivered(String shipmentId, ZonedDateTime deliveredAt) {
        log.info("Marking shipment {} as delivered at {}", shipmentId, deliveredAt);
        
        OrderShipment shipment = shipmentRepository.findByShipmentId(shipmentId)
            .orElseThrow(() -> new IllegalArgumentException("Shipment not found: " + shipmentId));
        
        shipment.markDelivered(deliveredAt);
        shipmentRepository.save(shipment);
        
        // Record history
        OrderHistory history = new OrderHistory(
            shipment.getOrderId(),
            "ShipmentDelivered",
            ShipmentStatus.SHIPPED.toString(),
            ShipmentStatus.DELIVERED.toString(),
            "system"
        );
        history.addMetadata("shipmentId", shipmentId);
        history.addMetadata("deliveredAt", deliveredAt.toString());
        historyRepository.save(history);
        
        log.info("Shipment {} marked as delivered", shipmentId);
    }
    
    /**
     * Get all shipments for an order.
     */
    @Transactional(readOnly = true)
    public List<OrderShipment> getOrderShipments(String orderId) {
        return shipmentRepository.findByOrderId(orderId);
    }
    
    /**
     * Check if order has partial shipments.
     */
    @Transactional(readOnly = true)
    public boolean hasPartialShipments(String orderId) {
        List<OrderShipment> shipments = shipmentRepository.findByOrderId(orderId);
        return shipments.size() > 1;
    }
}
