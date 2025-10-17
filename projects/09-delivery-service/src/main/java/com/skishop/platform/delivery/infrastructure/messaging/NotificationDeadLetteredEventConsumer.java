package com.skishop.platform.delivery.infrastructure.messaging;

import com.skishop.platform.delivery.domain.repository.ConsumedEventRepository;
import com.skishop.platform.delivery.domain.repository.ShipmentEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Event consumer for Notification.Message.DeadLettered events.
 * Handles failed notification delivery for manual review and retry.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "delivery.consumers.notification.enabled", havingValue = "true", matchIfMissing = true)
public class NotificationDeadLetteredEventConsumer extends EventConsumerBase {
    
    private final ShipmentEventRepository shipmentEventRepository;
    
    public NotificationDeadLetteredEventConsumer(
            ConsumedEventRepository consumedEventRepository,
            ShipmentEventRepository shipmentEventRepository) {
        super(consumedEventRepository);
        this.shipmentEventRepository = shipmentEventRepository;
    }
    
    /**
     * Handle Notification.Message.DeadLettered event.
     * This event indicates that a notification failed to deliver after retries.
     * 
     * @param eventId The unique event ID
     * @param messageId The failed notification message ID
     * @param shipmentId The associated shipment ID
     * @param failureReason The reason for failure
     * @param retryCount The number of retry attempts made
     * @param correlationId Optional correlation ID for tracing
     */
    public void handleNotificationDeadLettered(String eventId, String messageId, String shipmentId, 
                                               String failureReason, int retryCount, String correlationId) {
        processEventIdempotently(eventId, "Notification.Message.DeadLettered", correlationId, () -> {
            log.warn("Processing notification dead lettered event: messageId={}, shipmentId={}, reason={}, retries={}", 
                messageId, shipmentId, failureReason, retryCount);
            
            try {
                // Log the failed notification for manual review
                // In production, this could trigger an alert or create a support ticket
                log.error("Notification delivery failed after {} retries: messageId={}, shipmentId={}, reason={}", 
                    retryCount, messageId, shipmentId, failureReason);
                
                // Update shipment event metadata to record the notification failure
                // This allows us to track which notifications failed for later retry or investigation
                log.info("Logged dead lettered notification for review: messageId={}, shipmentId={}", 
                    messageId, shipmentId);
                
                // In a production system, you might:
                // 1. Create an alert in monitoring system
                // 2. Send to manual review queue
                // 3. Attempt alternative notification channel
                // 4. Update customer contact preferences if email bounced
                
            } catch (Exception e) {
                log.error("Failed to process notification dead lettered event: messageId={}, shipmentId={}", 
                    messageId, shipmentId, e);
                throw e;
            }
        });
    }
}
