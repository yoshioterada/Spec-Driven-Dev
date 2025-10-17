package com.skishop.platform.sales.infrastructure.admin;

import com.skishop.platform.sales.domain.model.OutboxEvent;
import com.skishop.platform.sales.domain.model.OutboxStatus;
import com.skishop.platform.sales.infrastructure.messaging.publisher.EventPublisher;
import com.skishop.platform.sales.infrastructure.persistence.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Operational tooling for outbox event management.
 * Provides DLQ replay, manual retry, and event inspection capabilities.
 */
@Service
public class OutboxAdminService {
    
    private static final Logger log = LoggerFactory.getLogger(OutboxAdminService.class);
    
    private final OutboxEventRepository outboxEventRepository;
    private final EventPublisher eventPublisher;
    
    public OutboxAdminService(OutboxEventRepository outboxEventRepository,
                             EventPublisher eventPublisher) {
        this.outboxEventRepository = outboxEventRepository;
        this.eventPublisher = eventPublisher;
    }
    
    /**
     * Get all failed events (DLQ).
     */
    @Transactional(readOnly = true)
    public List<OutboxEvent> getFailedEvents() {
        return outboxEventRepository.findByStatusOrderByOccurredAtAsc(OutboxStatus.FAILED);
    }
    
    /**
     * Retry a specific failed event.
     */
    @Transactional
    public boolean retryFailedEvent(String eventId) {
        log.info("Retrying failed event: {}", eventId);
        
        OutboxEvent event = outboxEventRepository.findById(eventId)
            .orElseThrow(() -> new IllegalArgumentException("Event not found: " + eventId));
        
        if (event.getStatus() != OutboxStatus.FAILED) {
            log.warn("Event {} is not in FAILED status, current status: {}", eventId, event.getStatus());
            return false;
        }
        
        try {
            eventPublisher.publish(event);
            event.markPublished();
            outboxEventRepository.save(event);
            log.info("Successfully republished event: {}", eventId);
            return true;
        } catch (Exception e) {
            log.error("Failed to republish event: {}", eventId, e);
            return false;
        }
    }
    
    /**
     * Retry all failed events (DLQ replay).
     */
    @Transactional
    public int retryAllFailedEvents() {
        log.info("Starting DLQ replay for all failed events");
        
        List<OutboxEvent> failedEvents = getFailedEvents();
        int successCount = 0;
        
        for (OutboxEvent event : failedEvents) {
            try {
                eventPublisher.publish(event);
                event.markPublished();
                outboxEventRepository.save(event);
                successCount++;
                log.debug("Replayed event: {}", event.getId());
            } catch (Exception e) {
                log.error("Failed to replay event: {}", event.getId(), e);
            }
        }
        
        log.info("DLQ replay completed: {}/{} events successfully replayed", 
                 successCount, failedEvents.size());
        return successCount;
    }
    
    /**
     * Get count of events by status.
     */
    @Transactional(readOnly = true)
    public EventStatusCounts getEventStatusCounts() {
        long pending = outboxEventRepository.findByStatusOrderByOccurredAtAsc(OutboxStatus.PENDING).size();
        long published = outboxEventRepository.findByStatusOrderByOccurredAtAsc(OutboxStatus.PUBLISHED).size();
        long failed = outboxEventRepository.findByStatusOrderByOccurredAtAsc(OutboxStatus.FAILED).size();
        
        return new EventStatusCounts(pending, published, failed);
    }
    
    /**
     * Remove an event from outbox (admin cleanup operation).
     * Use with caution - typically for removing permanently failed/corrupted events from DLQ.
     */
    @Transactional
    public boolean removeEvent(String eventId) {
        log.warn("Admin removing event from outbox: {}", eventId);
        
        if (!outboxEventRepository.existsById(eventId)) {
            log.warn("Event not found for removal: {}", eventId);
            return false;
        }
        
        outboxEventRepository.deleteById(eventId);
        log.info("Event removed from outbox: {}", eventId);
        return true;
    }
    
    public record EventStatusCounts(long pending, long published, long failed) {}
}
