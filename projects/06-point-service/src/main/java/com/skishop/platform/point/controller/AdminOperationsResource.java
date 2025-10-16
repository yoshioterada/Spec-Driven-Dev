package com.skishop.platform.point.controller;

import com.skishop.platform.point.application.ExpirationService;
import com.skishop.platform.point.messaging.OutboxDispatcher;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/admin/v1/loyalty")
@Tag(name = "Admin Operations", description = "Administrative and operational endpoints for loyalty service")
public class AdminOperationsResource {

    private static final Logger logger = LoggerFactory.getLogger(AdminOperationsResource.class);

    private final OutboxDispatcher outboxDispatcher;
    private final ExpirationService expirationService;

    public AdminOperationsResource(OutboxDispatcher outboxDispatcher, ExpirationService expirationService) {
        this.outboxDispatcher = outboxDispatcher;
        this.expirationService = expirationService;
    }

    @PostMapping("/replay-outbox")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Replay outbox events", description = "Manually trigger outbox event dispatch for failed or stuck events")
    public ResponseEntity<Map<String, Object>> replayOutbox(
            @RequestHeader(value = "X-Admin-Reason", required = true) String reason,
            @RequestParam(defaultValue = "100") int batchSize) {
        
        logger.info("Admin requested outbox replay. Reason: {}, Batch size: {}", reason, batchSize);
        
        try {
            outboxDispatcher.dispatchPendingEvents();
            return ResponseEntity.ok(Map.of(
                    "status", "success",
                    "message", "Outbox dispatch triggered",
                    "batchSize", batchSize,
                    "reason", reason
            ));
        } catch (Exception e) {
            logger.error("Failed to replay outbox", e);
            return ResponseEntity.internalServerError().body(Map.of(
                    "status", "error",
                    "message", e.getMessage()
            ));
        }
    }

    @PostMapping("/rebuild-projection")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Rebuild balance projections", description = "Recompute point balances from journal for reconciliation")
    public ResponseEntity<Map<String, Object>> rebuildProjection(
            @RequestHeader(value = "X-Admin-Reason", required = true) String reason,
            @RequestParam(required = false) String customerId) {
        
        logger.info("Admin requested projection rebuild. Reason: {}, CustomerId: {}", reason, customerId);
        
        // This would be implemented to:
        // 1. Lock the customer balance
        // 2. Recalculate from journal entries
        // 3. Update balance
        // 4. Create reconciliation audit log
        
        return ResponseEntity.ok(Map.of(
                "status", "not_implemented",
                "message", "Projection rebuild is a safe operation but requires careful implementation",
                "reason", reason,
                "customerId", customerId != null ? customerId : "all"
        ));
    }

    @PostMapping("/expiration/run")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Trigger expiration processing", description = "Manually run the expiration notification or processing job")
    public ResponseEntity<Map<String, Object>> runExpirationJob(
            @RequestHeader(value = "X-Admin-Reason", required = true) String reason,
            @RequestParam(defaultValue = "notification") String jobType) {
        
        logger.info("Admin requested expiration job execution. Reason: {}, Job type: {}", reason, jobType);
        
        try {
            if ("notification".equalsIgnoreCase(jobType)) {
                expirationService.notifyUpcomingExpirations();
                return ResponseEntity.ok(Map.of(
                        "status", "success",
                        "message", "Expiration notification job executed",
                        "jobType", jobType,
                        "reason", reason
                ));
            } else if ("processing".equalsIgnoreCase(jobType)) {
                expirationService.processExpiredPoints();
                return ResponseEntity.ok(Map.of(
                        "status", "success",
                        "message", "Expiration processing job executed",
                        "jobType", jobType,
                        "reason", reason
                ));
            } else {
                return ResponseEntity.badRequest().body(Map.of(
                        "status", "error",
                        "message", "Invalid job type. Must be 'notification' or 'processing'"
                ));
            }
        } catch (Exception e) {
            logger.error("Failed to run expiration job", e);
            return ResponseEntity.internalServerError().body(Map.of(
                    "status", "error",
                    "message", e.getMessage()
            ));
        }
    }

    @GetMapping("/health/detailed")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Get detailed service health", description = "Retrieve detailed health information for troubleshooting")
    public ResponseEntity<Map<String, Object>> getDetailedHealth() {
        // This would return detailed metrics:
        // - Outbox backlog count
        // - Pending expiration count
        // - Cache hit rates
        // - Database connection pool stats
        return ResponseEntity.ok(Map.of(
                "status", "healthy",
                "outboxBacklog", "metric_placeholder",
                "pendingExpirations", "metric_placeholder",
                "cacheHitRate", "metric_placeholder"
        ));
    }
}
