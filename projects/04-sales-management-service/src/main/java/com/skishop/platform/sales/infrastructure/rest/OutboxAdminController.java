package com.skishop.platform.sales.infrastructure.rest;

import com.skishop.platform.sales.domain.model.OutboxEvent;
import com.skishop.platform.sales.infrastructure.admin.OutboxAdminService;
import com.skishop.platform.sales.infrastructure.audit.AuditLogService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Admin endpoints for outbox management and operational tooling.
 * Requires admin role - RBAC enforcement per Spec §7.
 * Audit logging per Spec §14.
 */
@RestController
@RequestMapping("/api/v1/admin/outbox")
@org.springframework.security.access.prepost.PreAuthorize("hasAuthority('SCOPE_sales.admin')")
public class OutboxAdminController {
    
    private final OutboxAdminService outboxAdminService;
    private final AuditLogService auditLogService;
    
    public OutboxAdminController(
            OutboxAdminService outboxAdminService,
            AuditLogService auditLogService) {
        this.outboxAdminService = outboxAdminService;
        this.auditLogService = auditLogService;
    }
    
    @GetMapping("/failed")
    public ResponseEntity<List<OutboxEvent>> getFailedEvents() {
        auditLogService.logResourceAccess(
            getCurrentUser(), "outbox_event", "all", "VIEW_FAILED_EVENTS"
        );
        
        List<OutboxEvent> events = outboxAdminService.getFailedEvents();
        return ResponseEntity.ok(events);
    }
    
    @PostMapping("/failed/{eventId}/retry")
    public ResponseEntity<Map<String, Object>> retryFailedEvent(@PathVariable String eventId) {
        auditLogService.logResourceAccess(
            getCurrentUser(), "outbox_event", eventId, "RETRY_EVENT"
        );
        
        boolean success = outboxAdminService.retryFailedEvent(eventId);
        return ResponseEntity.ok(Map.of(
            "success", success,
            "eventId", eventId
        ));
    }
    
    @PostMapping("/failed/retry-all")
    public ResponseEntity<Map<String, Object>> retryAllFailedEvents() {
        auditLogService.logResourceAccess(
            getCurrentUser(), "outbox_event", "all", "RETRY_ALL_EVENTS"
        );
        
        int count = outboxAdminService.retryAllFailedEvents();
        return ResponseEntity.ok(Map.of(
            "replayedCount", count
        ));
    }
    
    @GetMapping("/status-counts")
    public ResponseEntity<OutboxAdminService.EventStatusCounts> getStatusCounts() {
        auditLogService.logResourceAccess(
            getCurrentUser(), "outbox_event", "all", "VIEW_STATUS_COUNTS"
        );
        
        OutboxAdminService.EventStatusCounts counts = outboxAdminService.getEventStatusCounts();
        return ResponseEntity.ok(counts);
    }
    
    /**
     * Remove a DLQ event (admin cleanup operation).
     * Per runbook specification.
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> removeEvent(@PathVariable String id) {
        String actor = getCurrentUser();
        
        auditLogService.logResourceAccess(
            actor, "outbox_event", id, "DELETE_EVENT"
        );
        
        boolean success = outboxAdminService.removeEvent(id);
        return ResponseEntity.ok(Map.of(
            "success", success,
            "eventId", id,
            "message", success ? "Event removed successfully" : "Event not found"
        ));
    }
    
    /**
     * Get current authenticated user from security context.
     */
    private String getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()) {
            return auth.getName();
        }
        return "anonymous";
    }
}
