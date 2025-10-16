package com.skishop.platform.cart.event;

import com.skishop.platform.cart.domain.OutboxEvent;
import com.skishop.platform.cart.domain.OutboxStatus;
import com.skishop.platform.cart.repository.OutboxEventRepository;
import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Outbox event dispatcher service.
 * Polls the outbox table and publishes pending events to Azure Service Bus.
 * Implements the transactional outbox pattern for reliable event publishing.
 */
@Service
public class OutboxEventDispatcher {

    private static final Logger logger = LoggerFactory.getLogger(OutboxEventDispatcher.class);
    private static final int MAX_RETRY_COUNT = 5;

    private final OutboxEventRepository outboxEventRepository;
    private final EventPublisher eventPublisher;

    public OutboxEventDispatcher(OutboxEventRepository outboxEventRepository,
                                 EventPublisher eventPublisher) {
        this.outboxEventRepository = outboxEventRepository;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Poll and publish pending outbox events.
     * Runs every 5 seconds.
     */
    @Scheduled(fixedDelay = 5000, initialDelay = 10000)
    @Transactional
    public void dispatchPendingEvents() {
        List<OutboxEvent> pendingEvents = outboxEventRepository.findByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING);

        if (pendingEvents.isEmpty()) {
            return;
        }

        logger.info("Dispatching {} pending outbox events", pendingEvents.size());

        for (OutboxEvent event : pendingEvents) {
            try {
                // Publish event to message broker
                eventPublisher.publish(event);

                // Mark as published
                event.setStatus(OutboxStatus.PUBLISHED);
                event.setPublishedAt(OffsetDateTime.now());
                outboxEventRepository.save(event);

                logger.debug("Published event {} of type {}", event.getId(), event.getEventType());

            } catch (Exception e) {
                logger.error("Failed to publish event {} (attempt {}): {}",
                        event.getId(), event.getRetryCount() + 1, e.getMessage());

                event.incrementRetryCount();

                if (event.getRetryCount() >= MAX_RETRY_COUNT) {
                    event.setStatus(OutboxStatus.FAILED);
                    logger.error("Event {} failed after {} retries, moving to FAILED status",
                            event.getId(), MAX_RETRY_COUNT);
                }

                outboxEventRepository.save(event);
            }
        }
    }

    /**
     * Manually retry failed events.
     */
    @Transactional
    public void retryFailedEvents() {
        List<OutboxEvent> failedEvents = outboxEventRepository.findByStatusOrderByCreatedAtAsc(OutboxStatus.FAILED);

        logger.info("Retrying {} failed outbox events", failedEvents.size());

        for (OutboxEvent event : failedEvents) {
            event.setStatus(OutboxStatus.PENDING);
            event.incrementRetryCount();
            outboxEventRepository.save(event);
        }
    }
}
