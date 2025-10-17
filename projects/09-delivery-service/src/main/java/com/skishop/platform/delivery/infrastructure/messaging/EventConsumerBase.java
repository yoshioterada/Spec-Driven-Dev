package com.skishop.platform.delivery.infrastructure.messaging;

import com.skishop.platform.delivery.domain.entity.ConsumedEvent;
import com.skishop.platform.delivery.domain.repository.ConsumedEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Base class for event consumers with idempotent processing support.
 * All event consumers should extend this class to inherit deduplication logic.
 */
@Slf4j
@RequiredArgsConstructor
public abstract class EventConsumerBase {
    
    private final ConsumedEventRepository consumedEventRepository;
    
    /**
     * Check if an event has already been processed.
     *
     * @param eventId The unique event ID
     * @return true if event was already consumed
     */
    protected boolean isEventAlreadyProcessed(String eventId) {
        return consumedEventRepository.existsByEventId(eventId);
    }
    
    /**
     * Mark an event as processed to prevent duplicate processing.
     *
     * @param eventId The unique event ID
     * @param eventType The event type (e.g., "Payment.Payment.Captured")
     * @param correlationId Optional correlation ID for tracing
     */
    @Transactional
    protected void markEventAsProcessed(String eventId, String eventType, String correlationId) {
        ConsumedEvent consumedEvent = ConsumedEvent.builder()
            .eventId(eventId)
            .eventType(eventType)
            .consumerName(this.getClass().getSimpleName())
            .consumedAt(Instant.now())
            .correlationId(correlationId)
            .build();
        
        consumedEventRepository.save(consumedEvent);
        log.debug("Marked event as processed: eventId={}, eventType={}, consumer={}", 
            eventId, eventType, this.getClass().getSimpleName());
    }
    
    /**
     * Process an event with automatic idempotency handling.
     *
     * @param eventId The unique event ID
     * @param eventType The event type
     * @param correlationId Optional correlation ID
     * @param processor The actual processing logic
     */
    @Transactional
    protected void processEventIdempotently(String eventId, String eventType, String correlationId, Runnable processor) {
        if (isEventAlreadyProcessed(eventId)) {
            log.info("Event already processed, skipping: eventId={}, eventType={}", eventId, eventType);
            return;
        }
        
        try {
            processor.run();
            markEventAsProcessed(eventId, eventType, correlationId);
            log.info("Event processed successfully: eventId={}, eventType={}", eventId, eventType);
        } catch (Exception e) {
            log.error("Failed to process event: eventId={}, eventType={}", eventId, eventType, e);
            throw e;
        }
    }
}
