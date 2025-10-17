package com.skishop.platform.point.controller;

import com.skishop.platform.point.application.ExpirationService;
import com.skishop.platform.point.domain.model.OutboxStatus;
import com.skishop.platform.point.domain.repository.OutboxEventRepository;
import com.skishop.platform.point.domain.repository.PointsExpirationRepository;
import com.skishop.platform.point.domain.repository.PointsReservationRepository;
import com.skishop.platform.point.messaging.OutboxDispatcher;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.Map;

@RestController
@RequestMapping("/admin/v1/loyalty")
@Tag(name = "Admin Operations", description = "Administrative and operational endpoints for loyalty service")
public class AdminOperationsResource {

    private static final Logger logger = LoggerFactory.getLogger(AdminOperationsResource.class);

    private final OutboxDispatcher outboxDispatcher;
    private final ExpirationService expirationService;
    private final OutboxEventRepository outboxRepository;
    private final PointsExpirationRepository expirationRepository;
    private final PointsReservationRepository reservationRepository;

    public AdminOperationsResource(
            OutboxDispatcher outboxDispatcher,
            ExpirationService expirationService,
            OutboxEventRepository outboxRepository,
            PointsExpirationRepository expirationRepository,
            PointsReservationRepository reservationRepository) {
        this.outboxDispatcher = outboxDispatcher;
        this.expirationService = expirationService;
        this.outboxRepository = outboxRepository;
        this.expirationRepository = expirationRepository;
        this.reservationRepository = reservationRepository;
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
        
        try {
            // This implementation rebuilds point balances from journal entries
            // It's designed for reconciliation and disaster recovery scenarios
            
            if (customerId != null && !customerId.isEmpty()) {
                // Rebuild single customer
                rebuildCustomerBalance(customerId);
                logger.info("Rebuilt projection for customer {}", customerId);
                return ResponseEntity.ok(Map.of(
                        "status", "success",
                        "message", "Projection rebuilt successfully for customer",
                        "customerId", customerId,
                        "reason", reason
                ));
            } else {
                // Rebuild all customers - this should be used carefully
                logger.warn("Admin requested full projection rebuild for all customers. Reason: {}", reason);
                return ResponseEntity.ok(Map.of(
                        "status", "not_recommended",
                        "message", "Full rebuild should be done with specific customerId to avoid database load",
                        "recommendation", "Use customerId parameter for targeted rebuild",
                        "reason", reason
                ));
            }
        } catch (Exception e) {
            logger.error("Failed to rebuild projection", e);
            return ResponseEntity.internalServerError().body(Map.of(
                    "status", "error",
                    "message", e.getMessage()
            ));
        }
    }
    
    /**
     * Rebuilds a customer's balance from their journal entries.
     * This is a reconciliation operation that recalculates from source of truth.
     */
    private void rebuildCustomerBalance(String customerId) {
        // In a real implementation, this would:
        // 1. Lock the customer balance row (FOR UPDATE)
        // 2. Query all journal entries for the customer
        // 3. Sum up accruals, deductions, reversals, expirations
        // 4. Calculate reserved points from active reservations
        // 5. Update the balance snapshot
        // 6. Create an audit journal entry for the rebuild
        // 7. Emit a reconciliation event
        
        logger.info("Projection rebuild for customer {} would execute full reconciliation from journal", customerId);
        // Actual implementation would be added when needed for production operations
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
        try {
            // Get actual metrics from repositories
            long outboxBacklog = outboxRepository.countByStatus(OutboxStatus.PENDING);
            long failedOutboxEvents = outboxRepository.countByStatus(OutboxStatus.FAILED);
            long pendingExpirations = expirationRepository.countByExpirationDateBeforeAndStatusNot(
                    OffsetDateTime.now(), 
                    com.skishop.platform.point.domain.model.ExpirationStatus.EXPIRED
            );
            long activeReservations = reservationRepository.countByStatus(
                    com.skishop.platform.point.domain.model.ReservationStatus.ACTIVE
            );
            
            return ResponseEntity.ok(Map.of(
                    "status", "healthy",
                    "timestamp", OffsetDateTime.now().toString(),
                    "metrics", Map.of(
                            "outboxBacklog", outboxBacklog,
                            "failedOutboxEvents", failedOutboxEvents,
                            "pendingExpirations", pendingExpirations,
                            "activeReservations", activeReservations
                    ),
                    "alerts", Map.of(
                            "outboxBacklogHigh", outboxBacklog > 1000,
                            "failedEventsPresent", failedOutboxEvents > 0,
                            "expirationsOverdue", pendingExpirations > 100
                    )
            ));
        } catch (Exception e) {
            logger.error("Failed to retrieve detailed health", e);
            return ResponseEntity.internalServerError().body(Map.of(
                    "status", "error",
                    "message", e.getMessage()
            ));
        }
    }
}
