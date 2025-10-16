package com.skishop.platform.sales.application.service;

import com.skishop.platform.sales.domain.model.*;
import com.skishop.platform.sales.infrastructure.persistence.ProcurementTaskRepository;
import com.skishop.platform.sales.infrastructure.persistence.OrderHistoryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.List;

/**
 * Application service for procurement task management.
 * Handles backorder creation, vendor coordination, and procurement tracking.
 */
@Service
public class ProcurementApplicationService {
    
    private static final Logger log = LoggerFactory.getLogger(ProcurementApplicationService.class);
    
    private final ProcurementTaskRepository procurementRepository;
    private final OrderHistoryRepository historyRepository;
    
    public ProcurementApplicationService(ProcurementTaskRepository procurementRepository,
                                        OrderHistoryRepository historyRepository) {
        this.procurementRepository = procurementRepository;
        this.historyRepository = historyRepository;
    }
    
    /**
     * Create a procurement task for backorder items.
     */
    @Transactional
    public ProcurementTask createProcurementTask(String orderId, String orderLineId, 
                                                 String sku, Integer quantity) {
        log.info("Creating procurement task for order {} line {} - SKU: {}, Qty: {}", 
                 orderId, orderLineId, sku, quantity);
        
        ProcurementTask task = new ProcurementTask(orderId, orderLineId, sku, quantity);
        ProcurementTask saved = procurementRepository.save(task);
        
        // Record history
        OrderHistory history = new OrderHistory(
            orderId,
            "BackorderCreated",
            null,
            ProcurementStatus.PENDING.toString(),
            "system"
        );
        history.setReason("Insufficient inventory - procurement initiated");
        history.addMetadata("procurementTaskId", saved.getId());
        history.addMetadata("sku", sku);
        history.addMetadata("quantity", quantity);
        historyRepository.save(history);
        
        log.info("Procurement task {} created successfully", saved.getId());
        return saved;
    }
    
    /**
     * Assign vendor to procurement task.
     */
    @Transactional
    public void assignVendor(String taskId, String vendorId, ZonedDateTime expectedShipDate) {
        log.info("Assigning vendor {} to procurement task {} with expected ship date {}", 
                 vendorId, taskId, expectedShipDate);
        
        ProcurementTask task = procurementRepository.findById(taskId)
            .orElseThrow(() -> new IllegalArgumentException("Procurement task not found: " + taskId));
        
        task.setVendorId(vendorId);
        task.setExpectedShipDate(expectedShipDate);
        task.updateStatus(ProcurementStatus.ORDERED);
        procurementRepository.save(task);
        
        // Record history
        OrderHistory history = new OrderHistory(
            task.getOrderId(),
            "ProcurementVendorAssigned",
            ProcurementStatus.PENDING.toString(),
            ProcurementStatus.ORDERED.toString(),
            "system"
        );
        history.addMetadata("procurementTaskId", taskId);
        history.addMetadata("vendorId", vendorId);
        history.addMetadata("expectedShipDate", expectedShipDate.toString());
        historyRepository.save(history);
        
        log.info("Vendor {} assigned to procurement task {}", vendorId, taskId);
    }
    
    /**
     * Mark procurement task as completed.
     */
    @Transactional
    public void completeProcurementTask(String taskId) {
        log.info("Completing procurement task {}", taskId);
        
        ProcurementTask task = procurementRepository.findById(taskId)
            .orElseThrow(() -> new IllegalArgumentException("Procurement task not found: " + taskId));
        
        task.updateStatus(ProcurementStatus.COMPLETED);
        procurementRepository.save(task);
        
        // Record history
        OrderHistory history = new OrderHistory(
            task.getOrderId(),
            "ProcurementCompleted",
            task.getStatus().toString(),
            ProcurementStatus.COMPLETED.toString(),
            "system"
        );
        history.addMetadata("procurementTaskId", taskId);
        history.addMetadata("sku", task.getSku());
        historyRepository.save(history);
        
        log.info("Procurement task {} completed", taskId);
    }
    
    /**
     * Get all procurement tasks for an order.
     */
    @Transactional(readOnly = true)
    public List<ProcurementTask> getOrderProcurementTasks(String orderId) {
        return procurementRepository.findByOrderId(orderId);
    }
    
    /**
     * Get all pending procurement tasks.
     */
    @Transactional(readOnly = true)
    public List<ProcurementTask> getPendingTasks() {
        return procurementRepository.findByStatusOrderByCreatedAtAsc(ProcurementStatus.PENDING);
    }
}
