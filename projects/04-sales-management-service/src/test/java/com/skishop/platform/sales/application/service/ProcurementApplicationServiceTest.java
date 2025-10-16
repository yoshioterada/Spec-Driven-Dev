package com.skishop.platform.sales.application.service;

import com.skishop.platform.sales.domain.model.ProcurementStatus;
import com.skishop.platform.sales.domain.model.ProcurementTask;
import com.skishop.platform.sales.infrastructure.persistence.OrderHistoryRepository;
import com.skishop.platform.sales.infrastructure.persistence.ProcurementTaskRepository;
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
class ProcurementApplicationServiceTest {
    
    @Mock
    private ProcurementTaskRepository procurementRepository;
    
    @Mock
    private OrderHistoryRepository historyRepository;
    
    private ProcurementApplicationService procurementService;
    
    @BeforeEach
    void setUp() {
        procurementService = new ProcurementApplicationService(procurementRepository, historyRepository);
    }
    
    @Test
    void shouldCreateProcurementTask() {
        // Given
        String orderId = "order123";
        String orderLineId = "line456";
        String sku = "SKU-001";
        Integer quantity = 5;
        
        when(procurementRepository.save(any(ProcurementTask.class))).thenAnswer(i -> i.getArgument(0));
        
        // When
        ProcurementTask task = procurementService.createProcurementTask(orderId, orderLineId, sku, quantity);
        
        // Then
        assertNotNull(task);
        assertEquals(orderId, task.getOrderId());
        assertEquals(orderLineId, task.getOrderLineId());
        assertEquals(sku, task.getSku());
        assertEquals(quantity, task.getQuantityNeeded());
        assertEquals(ProcurementStatus.PENDING, task.getStatus());
        verify(procurementRepository).save(any(ProcurementTask.class));
        verify(historyRepository).save(any());
    }
    
    @Test
    void shouldAssignVendor() {
        // Given
        String taskId = "task123";
        ProcurementTask task = new ProcurementTask("order123", "line456", "SKU-001", 5);
        String vendorId = "vendor789";
        ZonedDateTime expectedShipDate = ZonedDateTime.now().plusDays(7);
        
        when(procurementRepository.findById(taskId)).thenReturn(Optional.of(task));
        
        // When
        procurementService.assignVendor(taskId, vendorId, expectedShipDate);
        
        // Then
        assertEquals(vendorId, task.getVendorId());
        assertEquals(expectedShipDate, task.getExpectedShipDate());
        assertEquals(ProcurementStatus.ORDERED, task.getStatus());
        verify(procurementRepository).save(task);
        verify(historyRepository).save(any());
    }
    
    @Test
    void shouldCompleteProcurementTask() {
        // Given
        String taskId = "task123";
        ProcurementTask task = new ProcurementTask("order123", "line456", "SKU-001", 5);
        
        when(procurementRepository.findById(taskId)).thenReturn(Optional.of(task));
        
        // When
        procurementService.completeProcurementTask(taskId);
        
        // Then
        assertEquals(ProcurementStatus.COMPLETED, task.getStatus());
        assertNotNull(task.getCompletedAt());
        verify(procurementRepository).save(task);
        verify(historyRepository).save(any());
    }
}
