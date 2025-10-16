package com.skishop.platform.sales.application.service;

import com.skishop.platform.sales.domain.model.OrderShipment;
import com.skishop.platform.sales.domain.model.ShipmentStatus;
import com.skishop.platform.sales.infrastructure.persistence.OrderHistoryRepository;
import com.skishop.platform.sales.infrastructure.persistence.OrderShipmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.ZonedDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ShipmentPlanningServiceTest {
    
    @Mock
    private OrderShipmentRepository shipmentRepository;
    
    @Mock
    private OrderHistoryRepository historyRepository;
    
    private ShipmentPlanningService shipmentPlanningService;
    
    @BeforeEach
    void setUp() {
        shipmentPlanningService = new ShipmentPlanningService(shipmentRepository, historyRepository);
    }
    
    @Test
    void shouldCreateShipment() {
        // Given
        String orderId = "order123";
        String shipmentId = "shipment456";
        String warehouseId = "warehouse789";
        
        when(shipmentRepository.save(any(OrderShipment.class))).thenAnswer(i -> i.getArgument(0));
        
        // When
        OrderShipment shipment = shipmentPlanningService.createShipment(orderId, shipmentId, warehouseId);
        
        // Then
        assertNotNull(shipment);
        assertEquals(orderId, shipment.getOrderId());
        assertEquals(shipmentId, shipment.getShipmentId());
        assertEquals(warehouseId, shipment.getWarehouseId());
        assertEquals(ShipmentStatus.PENDING, shipment.getStatus());
        verify(shipmentRepository).save(any(OrderShipment.class));
        verify(historyRepository).save(any());
    }
    
    @Test
    void shouldMarkShipmentShipped() {
        // Given
        String shipmentId = "shipment456";
        OrderShipment shipment = new OrderShipment("order123", shipmentId, "warehouse789");
        
        when(shipmentRepository.findByShipmentId(shipmentId)).thenReturn(Optional.of(shipment));
        
        // When
        shipmentPlanningService.markShipmentShipped(shipmentId, "DHL", "TRACK123");
        
        // Then
        assertEquals(ShipmentStatus.SHIPPED, shipment.getStatus());
        assertEquals("DHL", shipment.getCarrier());
        assertEquals("TRACK123", shipment.getTrackingNumber());
        assertNotNull(shipment.getShippedAt());
        verify(shipmentRepository).save(shipment);
        verify(historyRepository).save(any());
    }
    
    @Test
    void shouldMarkShipmentDelivered() {
        // Given
        String shipmentId = "shipment456";
        OrderShipment shipment = new OrderShipment("order123", shipmentId, "warehouse789");
        ZonedDateTime deliveryTime = ZonedDateTime.now();
        
        when(shipmentRepository.findByShipmentId(shipmentId)).thenReturn(Optional.of(shipment));
        
        // When
        shipmentPlanningService.markShipmentDelivered(shipmentId, deliveryTime);
        
        // Then
        assertEquals(ShipmentStatus.DELIVERED, shipment.getStatus());
        assertEquals(deliveryTime, shipment.getDeliveredAt());
        verify(shipmentRepository).save(shipment);
        verify(historyRepository).save(any());
    }
}
