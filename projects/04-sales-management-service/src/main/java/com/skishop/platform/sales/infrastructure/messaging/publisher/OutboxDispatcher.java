package com.skishop.platform.sales.infrastructure.messaging.publisher;

import com.skishop.platform.sales.domain.model.OutboxEvent;
import com.skishop.platform.sales.domain.model.OutboxStatus;
import com.skishop.platform.sales.infrastructure.metrics.OrderMetrics;
import com.skishop.platform.sales.infrastructure.persistence.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class OutboxDispatcher {
    
    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);
    private static final int MAX_RETRY_COUNT = 5;
    
    private final OutboxEventRepository outboxEventRepository;
    private final EventPublisher eventPublisher;
    private final OrderMetrics orderMetrics;
    
    public OutboxDispatcher(OutboxEventRepository outboxEventRepository, 
                           EventPublisher eventPublisher,
                           OrderMetrics orderMetrics) {
        this.outboxEventRepository = outboxEventRepository;
        this.eventPublisher = eventPublisher;
        this.orderMetrics = orderMetrics;
    }
    
    @Scheduled(fixedDelay = 5000) // Run every 5 seconds
    @Transactional
    public void dispatchPendingEvents() {
        List<OutboxEvent> pendingEvents = outboxEventRepository.findByStatusOrderByOccurredAtAsc(OutboxStatus.PENDING);
        
        if (pendingEvents.isEmpty()) {
            return;
        }
        
        log.info("Dispatching {} pending outbox events", pendingEvents.size());
        
        for (OutboxEvent event : pendingEvents) {
            try {
                if (event.getRetryCount() >= MAX_RETRY_COUNT) {
                    event.markFailed();
                    outboxEventRepository.save(event);
                    orderMetrics.recordOutboxEventFailed(event.getType());
                    log.error("Event {} exceeded max retries, marking as failed", event.getId());
                    continue;
                }
                
                // Publish to Service Bus
                eventPublisher.publish(event);
                
                // Mark as published
                event.markPublished();
                outboxEventRepository.save(event);
                orderMetrics.recordOutboxEventPublished(event.getType());
                
                log.debug("Successfully published event: {} of type: {}", event.getId(), event.getType());
                
            } catch (Exception e) {
                log.error("Failed to publish event: {}", event.getId(), e);
                event.markFailed();
                outboxEventRepository.save(event);
                orderMetrics.recordOutboxEventFailed(event.getType());
            }
        }
    }
}
