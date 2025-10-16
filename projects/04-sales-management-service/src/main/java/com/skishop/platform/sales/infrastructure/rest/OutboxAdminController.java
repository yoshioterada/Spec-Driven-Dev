package com.skishop.platform.sales.infrastructure.rest;

import com.skishop.platform.sales.domain.model.OutboxEvent;
import com.skishop.platform.sales.infrastructure.admin.OutboxAdminService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Admin endpoints for outbox management and operational tooling.
 * Requires admin role - RBAC enforcement per Spec §7.
 */
@RestController
@RequestMapping("/api/v1/admin/outbox")
@org.springframework.security.access.prepost.PreAuthorize("hasAuthority('SCOPE_sales.admin')")
public class OutboxAdminController {
    
    private final OutboxAdminService outboxAdminService;
    
    public OutboxAdminController(OutboxAdminService outboxAdminService) {
        this.outboxAdminService = outboxAdminService;
    }
    
    @GetMapping("/failed")
    public ResponseEntity<List<OutboxEvent>> getFailedEvents() {
        List<OutboxEvent> events = outboxAdminService.getFailedEvents();
        return ResponseEntity.ok(events);
    }
    
    @PostMapping("/failed/{eventId}/retry")
    public ResponseEntity<Map<String, Object>> retryFailedEvent(@PathVariable String eventId) {
        boolean success = outboxAdminService.retryFailedEvent(eventId);
        return ResponseEntity.ok(Map.of(
            "success", success,
            "eventId", eventId
        ));
    }
    
    @PostMapping("/failed/retry-all")
    public ResponseEntity<Map<String, Object>> retryAllFailedEvents() {
        int count = outboxAdminService.retryAllFailedEvents();
        return ResponseEntity.ok(Map.of(
            "replayedCount", count
        ));
    }
    
    @GetMapping("/status-counts")
    public ResponseEntity<OutboxAdminService.EventStatusCounts> getStatusCounts() {
        OutboxAdminService.EventStatusCounts counts = outboxAdminService.getEventStatusCounts();
        return ResponseEntity.ok(counts);
    }
}
