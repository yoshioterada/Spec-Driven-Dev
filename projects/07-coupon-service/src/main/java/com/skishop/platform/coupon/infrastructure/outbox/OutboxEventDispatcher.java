package com.skishop.platform.coupon.infrastructure.outbox;

import com.skishop.platform.coupon.observability.MetricsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

@Service
public class OutboxEventDispatcher {

    private static final Logger logger = LoggerFactory.getLogger(OutboxEventDispatcher.class);
    private static final int BATCH_SIZE = 10;

    private final OutboxEventRepository outboxEventRepository;
    private final MetricsService metricsService;

    public OutboxEventDispatcher(OutboxEventRepository outboxEventRepository,
                                MetricsService metricsService) {
        this.outboxEventRepository = outboxEventRepository;
        this.metricsService = metricsService;
    }

    @Scheduled(fixedDelay = 5000) // Run every 5 seconds
    @Transactional
    public void dispatchPendingEvents() {
        List<OutboxEvent> pendingEvents = outboxEventRepository.findPendingEventsForProcessing(BATCH_SIZE);
        
        if (pendingEvents.isEmpty()) {
            return;
        }
        
        logger.info("Dispatching {} pending outbox events", pendingEvents.size());
        
        // Track backlog
        metricsService.recordOutboxBacklog(pendingEvents.size());
        
        for (OutboxEvent event : pendingEvents) {
            try {
                // TODO: In Phase 2, this will publish to Azure Service Bus
                // For now, just mark as published (stub implementation)
                logger.debug("Publishing event: {} for aggregate: {}", event.getEventType(), event.getAggregateId());
                
                event.setStatus(OutboxStatus.PUBLISHED);
                event.setPublishedAt(OffsetDateTime.now());
                outboxEventRepository.save(event);
                
                logger.debug("Event published successfully: {}", event.getId());
            } catch (Exception e) {
                logger.error("Failed to publish event: {}", event.getId(), e);
                event.setRetryCount(event.getRetryCount() + 1);
                event.setErrorMessage(e.getMessage());
                
                if (event.getRetryCount() >= 5) {
                    event.setStatus(OutboxStatus.FAILED);
                    logger.error("Event failed after {} retries: {}", event.getRetryCount(), event.getId());
                }
                
                outboxEventRepository.save(event);
            }
        }
    }
}
