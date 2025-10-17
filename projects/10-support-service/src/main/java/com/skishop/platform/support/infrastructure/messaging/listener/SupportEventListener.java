package com.skishop.platform.support.infrastructure.messaging.listener;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.support.application.command.CreateCaseCommand;
import com.skishop.platform.support.application.command.CloseCaseCommand;
import com.skishop.platform.support.application.command.EscalateCaseCommand;
import com.skishop.platform.support.application.command.AddNoteCommand;
import com.skishop.platform.support.application.service.CaseApplicationService;
import com.skishop.platform.support.domain.entity.SupportCase;
import com.skishop.platform.support.domain.repository.SupportCaseRepository;
import com.skishop.platform.support.domain.valueobject.NoteVisibility;
import com.skishop.platform.support.domain.valueobject.Severity;
import com.skishop.platform.support.infrastructure.messaging.events.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Optional;

/**
 * Event listener for consuming events from other microservices.
 * Handles incoming events from Delivery, Returns, Payment, and Sales services
 * to automatically create and update support cases.
 */
@Service
public class SupportEventListener {

    private static final Logger log = LoggerFactory.getLogger(SupportEventListener.class);
    private static final Duration IDEMPOTENCY_TTL = Duration.ofMinutes(30);

    private final CaseApplicationService applicationService;
    private final SupportCaseRepository caseRepository;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public SupportEventListener(
        CaseApplicationService applicationService,
        SupportCaseRepository caseRepository,
        StringRedisTemplate redisTemplate,
        ObjectMapper objectMapper
    ) {
        this.applicationService = applicationService;
        this.caseRepository = caseRepository;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * Handle shipment exception events from Delivery Service.
     * Creates a new support case for delivery issues.
     */
    public void onShipmentException(FulfillmentShipmentExceptionEvent event) {
        String idempotencyKey = "event:shipment:exception:" + event.eventId();
        
        if (isAlreadyProcessed(idempotencyKey)) {
            log.debug("Event {} already processed, skipping", event.eventId());
            return;
        }

        try {
            log.info("Processing shipment exception event {} for shipment {}", 
                event.eventId(), event.shipmentId());

            // Check if case already exists for this shipment
            Optional<SupportCase> existingCase = caseRepository.findByShipmentId(event.shipmentId());
            
            if (existingCase.isPresent()) {
                // Add note to existing case
                AddNoteCommand noteCommand = new AddNoteCommand(
                    existingCase.get().getCaseId(),
                    "system",
                    NoteVisibility.INTERNAL,
                    String.format("Shipment exception update: %s. Carrier: %s. ETA delta: %s",
                        event.exceptionDescription(), event.carrierName(), event.etaDelta())
                );
                applicationService.addNote(noteCommand);
                log.info("Added note to existing case {} for shipment {}", 
                    existingCase.get().getCaseId(), event.shipmentId());
            } else {
                // Create new case
                CreateCaseCommand command = new CreateCaseCommand(
                    event.userHash(),
                    "delivery-exception",
                    Severity.HIGH,
                    String.format("Delivery Exception: %s", event.exceptionType()),
                    String.format("Shipment %s encountered an exception: %s. Carrier: %s. Expected delay: %s",
                        event.shipmentId(), event.exceptionDescription(), 
                        event.carrierName(), event.etaDelta()),
                    event.orderId(),
                    event.shipmentId(),
                    null
                );

                SupportCase supportCase = applicationService.createCase(command);
                log.info("Created support case {} for shipment exception {}", 
                    supportCase.getCaseId(), event.shipmentId());
            }

            markAsProcessed(idempotencyKey);
        } catch (Exception e) {
            log.error("Error processing shipment exception event {}", event.eventId(), e);
            throw new RuntimeException("Failed to process shipment exception event", e);
        }
    }

    /**
     * Handle RMA created events from Returns Service.
     * Creates a new support case for product returns/defects.
     */
    public void onRmaCreated(ReturnRmaCreatedEvent event) {
        String idempotencyKey = "event:rma:created:" + event.eventId();
        
        if (isAlreadyProcessed(idempotencyKey)) {
            log.debug("Event {} already processed, skipping", event.eventId());
            return;
        }

        try {
            log.info("Processing RMA created event {} for RMA {}", event.eventId(), event.rmaId());

            // Check if case already exists for this RMA
            Optional<SupportCase> existingCase = caseRepository.findByRmaId(event.rmaId());
            
            if (existingCase.isEmpty()) {
                CreateCaseCommand command = new CreateCaseCommand(
                    event.userHash(),
                    "product-return",
                    Severity.MEDIUM,
                    String.format("Product Return - %s", event.defectType()),
                    String.format("RMA %s created. Defect type: %s. Reason: %s",
                        event.rmaId(), event.defectType(), event.reason()),
                    event.orderId(),
                    null,
                    event.rmaId()
                );

                SupportCase supportCase = applicationService.createCase(command);
                log.info("Created support case {} for RMA {}", supportCase.getCaseId(), event.rmaId());
            }

            markAsProcessed(idempotencyKey);
        } catch (Exception e) {
            log.error("Error processing RMA created event {}", event.eventId(), e);
            throw new RuntimeException("Failed to process RMA created event", e);
        }
    }

    /**
     * Handle RMA approved events from Returns Service.
     * Updates or closes the related support case.
     */
    public void onRmaApproved(ReturnRmaApprovedEvent event) {
        String idempotencyKey = "event:rma:approved:" + event.eventId();
        
        if (isAlreadyProcessed(idempotencyKey)) {
            log.debug("Event {} already processed, skipping", event.eventId());
            return;
        }

        try {
            log.info("Processing RMA approved event {} for RMA {}", event.eventId(), event.rmaId());

            Optional<SupportCase> existingCase = caseRepository.findByRmaId(event.rmaId());
            
            if (existingCase.isPresent()) {
                String caseId = existingCase.get().getCaseId();
                
                // Add note about approval
                AddNoteCommand noteCommand = new AddNoteCommand(
                    caseId,
                    "system",
                    NoteVisibility.CUSTOMER,
                    String.format("RMA approved. Outcome: %s. Compensation: %s",
                        event.approvalOutcome(), event.compensationPlan())
                );
                applicationService.addNote(noteCommand);

                // Close the case if RMA is fully resolved
                if ("APPROVED".equalsIgnoreCase(event.approvalOutcome())) {
                    CloseCaseCommand closeCommand = new CloseCaseCommand(
                        caseId,
                        "RMA_APPROVED",
                        String.format("RMA %s approved and processed. Compensation: %s",
                            event.rmaId(), event.compensationPlan())
                    );
                    applicationService.closeCase(closeCommand);
                    log.info("Closed support case {} for approved RMA {}", caseId, event.rmaId());
                }
            }

            markAsProcessed(idempotencyKey);
        } catch (Exception e) {
            log.error("Error processing RMA approved event {}", event.eventId(), e);
            throw new RuntimeException("Failed to process RMA approved event", e);
        }
    }

    /**
     * Handle payment refund failed events from Payment Service.
     * Escalates the case for finance team intervention.
     */
    public void onRefundFailed(PaymentRefundFailedEvent event) {
        String idempotencyKey = "event:payment:refund:failed:" + event.eventId();
        
        if (isAlreadyProcessed(idempotencyKey)) {
            log.debug("Event {} already processed, skipping", event.eventId());
            return;
        }

        try {
            log.info("Processing refund failed event {} for order {}", 
                event.eventId(), event.orderId());

            // Check if case exists for this order
            Optional<SupportCase> existingCase = caseRepository.findByOrderId(event.orderId());
            
            if (existingCase.isPresent()) {
                String caseId = existingCase.get().getCaseId();
                
                // Add note about refund failure
                AddNoteCommand noteCommand = new AddNoteCommand(
                    caseId,
                    "system",
                    NoteVisibility.INTERNAL,
                    String.format("Payment refund failed. Payment Intent: %s. Reason: %s. Retry window: %s",
                        event.paymentIntentId(), event.failureReason(), event.retryWindow())
                );
                applicationService.addNote(noteCommand);

                // Escalate the case
                EscalateCaseCommand escalateCommand = new EscalateCaseCommand(
                    caseId,
                    "Payment refund failed - requires finance team intervention"
                );
                applicationService.escalateCase(escalateCommand);
                
                log.info("Escalated case {} due to refund failure", caseId);
            } else {
                // Create new case for refund failure
                CreateCaseCommand command = new CreateCaseCommand(
                    event.userHash(),
                    "payment-refund-failure",
                    Severity.CRITICAL,
                    "Payment Refund Failed",
                    String.format("Refund failed for payment %s. Reason: %s. Retry window: %s",
                        event.paymentIntentId(), event.failureReason(), event.retryWindow()),
                    event.orderId(),
                    null,
                    null
                );

                SupportCase supportCase = applicationService.createCase(command);
                
                // Immediately escalate
                EscalateCaseCommand escalateCommand = new EscalateCaseCommand(
                    supportCase.getCaseId(),
                    "Critical payment refund failure - requires immediate finance team attention"
                );
                applicationService.escalateCase(escalateCommand);
                
                log.info("Created and escalated support case {} for refund failure", 
                    supportCase.getCaseId());
            }

            markAsProcessed(idempotencyKey);
        } catch (Exception e) {
            log.error("Error processing refund failed event {}", event.eventId(), e);
            throw new RuntimeException("Failed to process refund failed event", e);
        }
    }

    /**
     * Handle order cancelled events from Sales Service.
     * Creates a case if cancellation is due to support issues.
     */
    public void onOrderCancelled(OrderCancelledEvent event) {
        String idempotencyKey = "event:order:cancelled:" + event.eventId();
        
        if (isAlreadyProcessed(idempotencyKey)) {
            log.debug("Event {} already processed, skipping", event.eventId());
            return;
        }

        try {
            log.info("Processing order cancelled event {} for order {}", 
                event.eventId(), event.orderId());

            // Only create case if cancellation reason indicates a support issue
            if (isSupportRelatedCancellation(event.cancellationReason())) {
                Optional<SupportCase> existingCase = caseRepository.findByOrderId(event.orderId());
                
                if (existingCase.isEmpty()) {
                    CreateCaseCommand command = new CreateCaseCommand(
                        event.userHash(),
                        "order-cancellation",
                        Severity.MEDIUM,
                        String.format("Order Cancelled: %s", event.cancellationReason()),
                        String.format("Order %s was cancelled. Reason: %s. Compensation hints: %s",
                            event.orderId(), event.cancellationReason(), event.compensationHints()),
                        event.orderId(),
                        null,
                        null
                    );

                    SupportCase supportCase = applicationService.createCase(command);
                    log.info("Created support case {} for cancelled order {}", 
                        supportCase.getCaseId(), event.orderId());
                }
            }

            markAsProcessed(idempotencyKey);
        } catch (Exception e) {
            log.error("Error processing order cancelled event {}", event.eventId(), e);
            throw new RuntimeException("Failed to process order cancelled event", e);
        }
    }

    /**
     * Handle notification message dead-lettered events from Notification Service.
     * Logs communication failure and may requeue notification via saga.
     */
    public void onNotificationDeadLettered(NotificationMessageDeadLetteredEvent event) {
        String idempotencyKey = "event:notification:dlq:" + event.messageId();
        
        if (isAlreadyProcessed(idempotencyKey)) {
            log.debug("Event {} already processed, skipping", event.messageId());
            return;
        }

        try {
            log.info("Processing notification DLQ event for message {} on channel {}", 
                event.messageId(), event.channel());

            // Find case by correlation ID if available
            // For now, just log the issue - full saga coordination would be implemented here
            log.warn("Notification failure: messageId={}, channel={}, failureDetail={}, correlationId={}", 
                event.messageId(), event.channel(), event.failureDetail(), event.correlationId());

            // Could create a case or add a note to existing case based on correlationId
            // This would require enhancing the case model to support correlation tracking

            markAsProcessed(idempotencyKey);
        } catch (Exception e) {
            log.error("Error processing notification DLQ event {}", event.messageId(), e);
            throw new RuntimeException("Failed to process notification DLQ event", e);
        }
    }

    /**
     * Handle recommendation model inference logged events from AI Advise Service.
     * Feeds AI quality metrics for feature flag threshold adjustments.
     */
    public void onRecommendationInferenceLogged(RecommendationModelInferenceLoggedEvent event) {
        String idempotencyKey = "event:recommendation:inference:" + event.caseId() + ":" + event.occurredAt();
        
        if (isAlreadyProcessed(idempotencyKey)) {
            log.debug("Event for case {} already processed, skipping", event.caseId());
            return;
        }

        try {
            log.info("Processing recommendation inference event for model {} on case {}", 
                event.modelName(), event.caseId());

            // Log AI quality metrics
            log.info("AI Inference - model={}, caseId={}, feedbackRating={}, promptHash={}", 
                event.modelName(), event.caseId(), event.feedbackRating(), event.promptHash());

            // This data would feed into AI feature flag threshold adjustments
            // Future enhancement: adjust FEAT_SUPPORT_AI_CLASSIFICATION based on feedback ratings

            markAsProcessed(idempotencyKey);
        } catch (Exception e) {
            log.error("Error processing recommendation inference event", e);
            throw new RuntimeException("Failed to process recommendation inference event", e);
        }
    }

    /**
     * Check if an event has already been processed (idempotency).
     */
    private boolean isAlreadyProcessed(String idempotencyKey) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(idempotencyKey));
    }

    /**
     * Mark an event as processed for idempotency.
     */
    private void markAsProcessed(String idempotencyKey) {
        redisTemplate.opsForValue().set(idempotencyKey, "processed", IDEMPOTENCY_TTL);
    }

    /**
     * Determine if an order cancellation reason warrants a support case.
     */
    private boolean isSupportRelatedCancellation(String reason) {
        if (reason == null) {
            return false;
        }
        
        String lowerReason = reason.toLowerCase();
        return lowerReason.contains("defect") ||
               lowerReason.contains("quality") ||
               lowerReason.contains("issue") ||
               lowerReason.contains("problem") ||
               lowerReason.contains("complaint") ||
               lowerReason.contains("dissatisfied");
    }
}
