package com.skishop.platform.sales.infrastructure.rest;

import com.skishop.platform.sales.application.service.ProcurementApplicationService;
import com.skishop.platform.sales.domain.model.ProcurementTask;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.ZonedDateTime;
import java.util.List;

/**
 * Admin endpoints for procurement task management.
 * Requires admin role - RBAC enforcement to be added in Phase 4.
 */
@RestController
@RequestMapping("/api/v1/procurement-tasks")
public class ProcurementController {
    
    private final ProcurementApplicationService procurementService;
    
    public ProcurementController(ProcurementApplicationService procurementService) {
        this.procurementService = procurementService;
    }
    
    @GetMapping
    public ResponseEntity<List<ProcurementTask>> getPendingTasks() {
        List<ProcurementTask> tasks = procurementService.getPendingTasks();
        return ResponseEntity.ok(tasks);
    }
    
    @GetMapping("/order/{orderId}")
    public ResponseEntity<List<ProcurementTask>> getOrderTasks(@PathVariable String orderId) {
        List<ProcurementTask> tasks = procurementService.getOrderProcurementTasks(orderId);
        return ResponseEntity.ok(tasks);
    }
    
    @PostMapping("/{taskId}/assign-vendor")
    public ResponseEntity<Void> assignVendor(
            @PathVariable String taskId,
            @RequestParam String vendorId,
            @RequestParam String expectedShipDate) {
        
        ZonedDateTime shipDate = ZonedDateTime.parse(expectedShipDate);
        procurementService.assignVendor(taskId, vendorId, shipDate);
        return ResponseEntity.ok().build();
    }
    
    @PostMapping("/{taskId}/complete")
    public ResponseEntity<Void> completeTask(@PathVariable String taskId) {
        procurementService.completeProcurementTask(taskId);
        return ResponseEntity.ok().build();
    }
}
