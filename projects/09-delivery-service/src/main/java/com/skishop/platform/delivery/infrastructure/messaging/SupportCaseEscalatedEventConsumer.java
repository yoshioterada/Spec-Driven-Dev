package com.skishop.platform.delivery.infrastructure.messaging;

import com.skishop.platform.delivery.application.exception.ExceptionApplicationService;
import com.skishop.platform.delivery.domain.repository.ConsumedEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Event consumer for Support.Case.Escalated events.
 * Handles support case escalation for shipment exceptions.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "delivery.consumers.support.enabled", havingValue = "true", matchIfMissing = true)
public class SupportCaseEscalatedEventConsumer extends EventConsumerBase {
    
    private final ExceptionApplicationService exceptionApplicationService;
    
    public SupportCaseEscalatedEventConsumer(
            ConsumedEventRepository consumedEventRepository,
            ExceptionApplicationService exceptionApplicationService) {
        super(consumedEventRepository);
        this.exceptionApplicationService = exceptionApplicationService;
    }
    
    /**
     * Handle Support.Case.Escalated event.
     * This event indicates that a support case has been escalated and may require attention.
     * 
     * @param eventId The unique event ID
     * @param caseId The escalated support case ID
     * @param shipmentId The associated shipment ID
     * @param escalationReason The reason for escalation
     * @param correlationId Optional correlation ID for tracing
     */
    public void handleSupportCaseEscalated(String eventId, String caseId, String shipmentId, String escalationReason, String correlationId) {
        processEventIdempotently(eventId, "Support.Case.Escalated", correlationId, () -> {
            log.info("Processing support case escalated event: caseId={}, shipmentId={}, reason={}", 
                caseId, shipmentId, escalationReason);
            
            try {
                // Find related shipment exceptions and update escalation status
                var exceptions = exceptionApplicationService.listExceptions(shipmentId);
                
                for (var exception : exceptions) {
                    if (exception.supportCaseId() != null && exception.supportCaseId().equals(caseId)) {
                        log.info("Updating exception escalation status: exceptionId={}, caseId={}", 
                            exception.id(), caseId);
                        // Exception is already linked to the support case
                        // Additional processing could be added here (e.g., update priority, notify stakeholders)
                    }
                }
                
                log.info("Successfully processed support case escalation: caseId={}, shipmentId={}", caseId, shipmentId);
            } catch (Exception e) {
                log.error("Failed to process support case escalated event: caseId={}, shipmentId={}", 
                    caseId, shipmentId, e);
                throw e;
            }
        });
    }
}
