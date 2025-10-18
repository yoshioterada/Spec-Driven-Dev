package com.skishop.platform.delivery.infrastructure.repair;

import com.skishop.platform.delivery.domain.entity.Shipment;
import com.skishop.platform.delivery.domain.entity.OutboxMessage;
import com.skishop.platform.delivery.domain.repository.ShipmentRepository;
import com.skishop.platform.delivery.domain.repository.OutboxMessageRepository;
import com.skishop.platform.delivery.infrastructure.cache.ShipmentCacheService;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Repair utility service providing operational recovery capabilities.
 * 
 * Implements:
 * - Event replay from outbox table for failed or stuck events
 * - Projection rebuilding to sync cache from database
 * - State reconciliation to detect and fix inconsistencies
 * 
 * All operations are audited and require admin scope.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "delivery.admin.enabled", havingValue = "true", matchIfMissing = true)
public class RepairUtilityService {

    private final OutboxMessageRepository outboxMessageRepository;
    private final ShipmentRepository shipmentRepository;
    private final ShipmentCacheService shipmentCacheService;

    /**
     * Replays failed events from the outbox table within a time window.
     * 
     * @param startTime beginning of time window
     * @param endTime end of time window
     * @param eventTypes optional filter by event types
     * @param performedBy actor performing the repair
     * @return count of replayed events
     */
    @Transactional
    public int replayFailedEvents(
            LocalDateTime startTime, 
            LocalDateTime endTime,
            List<String> eventTypes,
            String performedBy) {
        
        log.warn("REPAIR: Event replay initiated by {} for period {} to {}", 
            performedBy, startTime, endTime);
        
        // Find failed or stuck outbox messages
        List<OutboxMessage> failedMessages = outboxMessageRepository.findFailedMessages(
            startTime.atZone(ZoneId.systemDefault()).toInstant(),
            endTime.atZone(ZoneId.systemDefault()).toInstant()
        );
        
        // Filter by event types if specified
        if (eventTypes != null && !eventTypes.isEmpty()) {
            failedMessages = failedMessages.stream()
                .filter(msg -> eventTypes.contains(msg.getEventType()))
                .toList();
        }
        
        AtomicInteger replayedCount = new AtomicInteger(0);
        
        failedMessages.forEach(message -> {
            try {
                // Reset message status to PENDING to allow retry
                message.setStatus("PENDING");
                message.setLockedAt(null);
                outboxMessageRepository.save(message);
                
                replayedCount.incrementAndGet();
                
                log.info("REPAIR: Event {} reset for replay", message.getId());
            } catch (Exception e) {
                log.error("REPAIR: Failed to replay event {}", message.getId(), e);
            }
        });
        
        log.warn("REPAIR: Event replay completed. Replayed {} out of {} failed messages by {}", 
            replayedCount.get(), failedMessages.size(), performedBy);
        
        return replayedCount.get();
    }

    /**
     * Rebuilds cache projections from database source of truth.
     * 
     * @param projectionType type of projection to rebuild (e.g., "shipment", "pickup")
     * @param performedBy actor performing the repair
     * @return count of rebuilt projections
     */
    @Transactional(readOnly = true)
    public int rebuildProjections(String projectionType, String performedBy) {
        log.warn("REPAIR: Projection rebuild initiated by {} for type {}", 
            performedBy, projectionType);
        
        int rebuiltCount = 0;
        
        switch (projectionType.toLowerCase()) {
            case "shipment":
                rebuiltCount = rebuildShipmentProjections();
                break;
            case "pickup":
                // Pickup projections would be handled similarly
                log.info("REPAIR: Pickup projection rebuild not yet implemented");
                break;
            default:
                log.warn("REPAIR: Unknown projection type: {}", projectionType);
        }
        
        log.warn("REPAIR: Projection rebuild completed. Rebuilt {} projections by {}", 
            rebuiltCount, performedBy);
        
        return rebuiltCount;
    }

    /**
     * Reconciles state between database and cache to detect inconsistencies.
     * 
     * @param entityType type of entity to reconcile
     * @param performedBy actor performing the repair
     * @return reconciliation report
     */
    @Transactional(readOnly = true)
    public ReconciliationReport reconcileState(String entityType, String performedBy) {
        log.warn("REPAIR: State reconciliation initiated by {} for entity type {}", 
            performedBy, entityType);
        
        ReconciliationReport.ReconciliationReportBuilder reportBuilder = ReconciliationReport.builder()
            .entityType(entityType)
            .performedBy(performedBy)
            .timestamp(LocalDateTime.now());
        
        switch (entityType.toLowerCase()) {
            case "shipment":
                return reconcileShipments(reportBuilder);
            case "pickup":
                // Pickup reconciliation would be handled similarly
                return reportBuilder
                    .totalChecked(0)
                    .inconsistenciesFound(0)
                    .inconsistenciesFixed(0)
                    .build();
            default:
                log.warn("REPAIR: Unknown entity type: {}", entityType);
                return reportBuilder
                    .totalChecked(0)
                    .inconsistenciesFound(0)
                    .inconsistenciesFixed(0)
                    .build();
        }
    }

    /**
     * Rebuilds shipment projections from database.
     */
    private int rebuildShipmentProjections() {
        List<Shipment> allShipments = shipmentRepository.findAll();
        int rebuiltCount = 0;
        
        for (Shipment shipment : allShipments) {
            try {
                // Refresh cache from database
                shipmentCacheService.refreshShipmentCache(shipment);
                rebuiltCount++;
            } catch (Exception e) {
                log.error("REPAIR: Failed to rebuild projection for shipment {}", 
                    shipment.getId(), e);
            }
        }
        
        log.info("REPAIR: Rebuilt {} shipment projections", rebuiltCount);
        return rebuiltCount;
    }

    /**
     * Reconciles shipment state between database and cache.
     */
    private ReconciliationReport reconcileShipments(
            ReconciliationReport.ReconciliationReportBuilder reportBuilder) {
        
        List<Shipment> allShipments = shipmentRepository.findAll();
        int totalChecked = allShipments.size();
        int inconsistenciesFound = 0;
        int inconsistenciesFixed = 0;
        
        for (Shipment shipment : allShipments) {
            try {
                // Check if cache is consistent with database
                boolean isConsistent = shipmentCacheService.isConsistent(shipment);
                
                if (!isConsistent) {
                    inconsistenciesFound++;
                    
                    // Attempt to fix by refreshing from database
                    shipmentCacheService.refreshShipmentCache(shipment);
                    inconsistenciesFixed++;
                    
                    log.warn("REPAIR: Fixed inconsistency for shipment {}", shipment.getId());
                }
            } catch (Exception e) {
                log.error("REPAIR: Failed to reconcile shipment {}", shipment.getId(), e);
            }
        }
        
        log.info("REPAIR: Reconciled {} shipments, found {} inconsistencies, fixed {}", 
            totalChecked, inconsistenciesFound, inconsistenciesFixed);
        
        return reportBuilder
            .totalChecked(totalChecked)
            .inconsistenciesFound(inconsistenciesFound)
            .inconsistenciesFixed(inconsistenciesFixed)
            .build();
    }

    /**
     * Report detailing reconciliation results.
     */
    @Builder
    public record ReconciliationReport(
        String entityType,
        String performedBy,
        LocalDateTime timestamp,
        int totalChecked,
        int inconsistenciesFound,
        int inconsistenciesFixed
    ) {}
}
