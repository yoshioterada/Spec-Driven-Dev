package com.skishop.platform.delivery.api.controller;

import com.skishop.platform.delivery.infrastructure.repair.RepairUtilityService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Admin controller providing secured access to repair utilities.
 * Requires OAuth2 delivery.admin scope for all operations.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "delivery.admin.enabled", havingValue = "true", matchIfMissing = true)
public class AdminController {

    private final RepairUtilityService repairUtilityService;

    /**
     * Replays failed events from outbox table.
     * Requires admin scope and logs all operations for audit.
     */
    @PostMapping("/repair/replay-events")
    @PreAuthorize("hasAuthority('SCOPE_delivery.admin')")
    public ResponseEntity<Map<String, Object>> replayEvents(
            @RequestParam LocalDateTime startTime,
            @RequestParam LocalDateTime endTime,
            @RequestParam(required = false) List<String> eventTypes,
            Authentication authentication) {
        
        String performedBy = authentication.getName();
        log.warn("ADMIN ACTION: Event replay requested by {}", performedBy);
        
        int replayedCount = repairUtilityService.replayFailedEvents(
            startTime, endTime, eventTypes, performedBy);
        
        return ResponseEntity.ok(Map.of(
            "status", "completed",
            "replayedCount", replayedCount,
            "performedBy", performedBy,
            "timestamp", LocalDateTime.now()
        ));
    }

    /**
     * Rebuilds cache projections from database.
     * Requires admin scope and logs all operations for audit.
     */
    @PostMapping("/repair/rebuild-projections")
    @PreAuthorize("hasAuthority('SCOPE_delivery.admin')")
    public ResponseEntity<Map<String, Object>> rebuildProjections(
            @RequestParam String projectionType,
            Authentication authentication) {
        
        String performedBy = authentication.getName();
        log.warn("ADMIN ACTION: Projection rebuild requested by {}", performedBy);
        
        int rebuiltCount = repairUtilityService.rebuildProjections(projectionType, performedBy);
        
        return ResponseEntity.ok(Map.of(
            "status", "completed",
            "rebuiltCount", rebuiltCount,
            "projectionType", projectionType,
            "performedBy", performedBy,
            "timestamp", LocalDateTime.now()
        ));
    }

    /**
     * Reconciles state across database and cache.
     * Requires admin scope and logs all operations for audit.
     */
    @PostMapping("/repair/reconcile-state")
    @PreAuthorize("hasAuthority('SCOPE_delivery.admin')")
    public ResponseEntity<Map<String, Object>> reconcileState(
            @RequestParam String entityType,
            Authentication authentication) {
        
        String performedBy = authentication.getName();
        log.warn("ADMIN ACTION: State reconciliation requested by {}", performedBy);
        
        RepairUtilityService.ReconciliationReport report = 
            repairUtilityService.reconcileState(entityType, performedBy);
        
        return ResponseEntity.ok(Map.of(
            "status", "completed",
            "report", report,
            "entityType", entityType,
            "performedBy", performedBy,
            "timestamp", LocalDateTime.now()
        ));
    }
}
