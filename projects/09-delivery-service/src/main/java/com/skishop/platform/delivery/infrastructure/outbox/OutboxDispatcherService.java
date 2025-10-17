package com.skishop.platform.delivery.infrastructure.outbox;

import com.skishop.platform.delivery.domain.entity.OutboxMessage;
import com.skishop.platform.delivery.domain.repository.OutboxMessageRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Outbox dispatcher service for publishing pending events.
 * Implements the transactional outbox pattern for reliable event delivery.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@ConditionalOnProperty(name = "delivery.outbox.dispatcher.enabled", havingValue = "true")
public class OutboxDispatcherService {

    private final OutboxMessageRepository outboxMessageRepository;
    private final EventPublisher eventPublisher;

    /**
     * Poll and publish pending outbox messages.
     * Runs every 5 seconds by default.
     */
    @Scheduled(fixedDelayString = "${delivery.outbox.dispatcher.poll-interval-ms:5000}")
    @Transactional
    public void publishPendingMessages() {
        int batchSize = 50; // TODO: Make configurable
        List<OutboxMessage> pendingMessages = outboxMessageRepository.findPendingMessages(batchSize);
        
        if (pendingMessages.isEmpty()) {
            log.trace("No pending outbox messages to publish");
            return;
        }
        
        log.info("Publishing {} pending outbox messages", pendingMessages.size());
        
        for (OutboxMessage message : pendingMessages) {
            try {
                // Lock the message
                message.setLockedAt(Instant.now());
                outboxMessageRepository.save(message);
                
                // Publish the event
                eventPublisher.publish(message);
                
                // Mark as published
                message.setStatus("PUBLISHED");
                outboxMessageRepository.save(message);
                
                log.debug("Published outbox message: {} - {}", message.getEventType(), message.getId());
                
            } catch (Exception e) {
                log.error("Failed to publish outbox message: {} - {}", message.getId(), e.getMessage(), e);
                
                // Increment retry count
                message.setRetryCount(message.getRetryCount() + 1);
                message.setLastError(e.getMessage());
                message.setLockedAt(null);
                
                // Move to dead letter after max retries
                int maxRetries = 5; // TODO: Make configurable
                if (message.getRetryCount() >= maxRetries) {
                    message.setStatus("DEAD_LETTER");
                    log.error("Outbox message moved to dead letter after {} retries: {}", maxRetries, message.getId());
                }
                
                outboxMessageRepository.save(message);
            }
        }
    }

    /**
     * Get count of pending messages.
     * Useful for health checks and monitoring.
     */
    public long getPendingCount() {
        return outboxMessageRepository.count();
    }
}
