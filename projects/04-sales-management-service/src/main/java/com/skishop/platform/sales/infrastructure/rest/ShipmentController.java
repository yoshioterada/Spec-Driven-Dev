package com.skishop.platform.sales.infrastructure.rest;

import com.skishop.platform.sales.application.service.ShipmentPlanningService;
import com.skishop.platform.sales.domain.model.OrderShipment;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Endpoints for shipment tracking and management.
 */
@RestController
@RequestMapping("/api/v1/shipments")
public class ShipmentController {
    
    private final ShipmentPlanningService shipmentService;
    
    public ShipmentController(ShipmentPlanningService shipmentService) {
        this.shipmentService = shipmentService;
    }
    
    @GetMapping("/order/{orderId}")
    public ResponseEntity<List<OrderShipment>> getOrderShipments(@PathVariable String orderId) {
        List<OrderShipment> shipments = shipmentService.getOrderShipments(orderId);
        return ResponseEntity.ok(shipments);
    }
    
    @PostMapping("/{shipmentId}/mark-shipped")
    public ResponseEntity<Void> markShipped(
            @PathVariable String shipmentId,
            @RequestParam String carrier,
            @RequestParam String trackingNumber) {
        
        shipmentService.markShipmentShipped(shipmentId, carrier, trackingNumber);
        return ResponseEntity.ok().build();
    }
}
