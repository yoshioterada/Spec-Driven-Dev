package com.skishop.platform.aiadvise.service;

import com.skishop.platform.aiadvise.domain.OutboxMessage;
import com.skishop.platform.aiadvise.repository.OutboxMessageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Outbox dispatcher service - polls outbox table and publishes events
 * to Azure Service Bus using FOR UPDATE SKIP LOCKED pattern.
 */
@Service
@ConditionalOnProperty(name = "app.outbox.dispatcher.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxDispatcherService {

    private static final Logger logger = LoggerFactory.getLogger(OutboxDispatcherService.class);
    private static final int MAX_RETRIES = 5;

    private final OutboxMessageRepository outboxRepository;
    // TODO Phase 2: Inject Azure Service Bus sender when available

    public OutboxDispatcherService(OutboxMessageRepository outboxRepository) {
        this.outboxRepository = outboxRepository;
    }

    /**
     * Poll and dispatch pending outbox messages.
     * Runs every 2 seconds by default (configurable via app.outbox.dispatcher.poll-interval).
     */
    @Scheduled(fixedDelayString = "${app.outbox.dispatcher.poll-interval:2000}")
    @Transactional
    public void dispatchPendingMessages() {
        List<OutboxMessage> pendingMessages = outboxRepository.findPendingMessagesForProcessing();
        
        if (pendingMessages.isEmpty()) {
            return;
        }

        logger.debug("Found {} pending outbox messages to dispatch", pendingMessages.size());

        for (OutboxMessage message : pendingMessages) {
            try {
                dispatchMessage(message);
            } catch (Exception e) {
                logger.error("Error dispatching outbox message {}: {}", 
                           message.getId(), e.getMessage(), e);
                handleDispatchFailure(message, e);
            }
        }
    }

    /**
     * Dispatch a single outbox message.
     */
    private void dispatchMessage(OutboxMessage message) {
        logger.debug("Dispatching outbox message: {} of type: {}", 
                    message.getId(), message.getEventType());

        // TODO Phase 2: Actual Service Bus publishing
        // For now, just simulate successful dispatch
        // In production, this would:
        // 1. Serialize payload to JSON
        // 2. Create Service Bus message with event envelope
        // 3. Add HMAC signature
        // 4. Send to appropriate topic
        // 5. Handle acknowledgment
        
        simulateServiceBusPublish(message);

        // Mark as processed
        message.markAsProcessed();
        outboxRepository.save(message);

        logger.info("Successfully dispatched outbox message: {}", message.getId());
    }

    /**
     * Simulate Service Bus publishing for Phase 2.
     * Phase 3 will add actual Azure Service Bus integration.
     */
    private void simulateServiceBusPublish(OutboxMessage message) {
        // Simulate network delay
        try {
            Thread.sleep(10);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        // Log what would be published
        logger.debug("Would publish to Service Bus - Type: {}, Payload keys: {}", 
                    message.getEventType(), 
                    message.getPayload().keySet());
    }

    /**
     * Handle message dispatch failure with retry logic.
     */
    private void handleDispatchFailure(OutboxMessage message, Exception error) {
        if (message.getRetryCount() >= MAX_RETRIES) {
            logger.error("Max retries exceeded for outbox message: {}, marking as failed", 
                        message.getId());
            message.markAsFailed(error.getMessage());
        } else {
            logger.warn("Dispatch failed for outbox message: {}, will retry. Attempt: {}", 
                       message.getId(), message.getRetryCount() + 1);
            message.resetForRetry();
        }
        
        outboxRepository.save(message);
    }

    /**
     * Get metrics about outbox processing.
     */
    public OutboxMetrics getMetrics() {
        long pending = outboxRepository.countByStatus("PENDING");
        long processed = outboxRepository.countByStatus("PROCESSED");
        long failed = outboxRepository.countByStatus("FAILED");
        
        return new OutboxMetrics(pending, processed, failed);
    }

    /**
     * Metrics record for outbox status.
     */
    public record OutboxMetrics(
        long pendingCount,
        long processedCount,
        long failedCount
    ) {}
}
