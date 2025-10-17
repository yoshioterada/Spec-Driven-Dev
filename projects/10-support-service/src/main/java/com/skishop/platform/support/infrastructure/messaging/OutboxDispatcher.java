package com.skishop.platform.support.infrastructure.messaging;

import com.skishop.platform.support.domain.entity.OutboxEvent;
import com.skishop.platform.support.domain.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Dispatcher service that processes outbox events and publishes them to Azure Service Bus.
 * Implements the transactional outbox pattern for reliable message delivery.
 */
@Service
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);

    private final OutboxEventRepository outboxRepository;
    private final ServiceBusPublisher serviceBusPublisher;

    @Value("${support.outbox.batch-size:50}")
    private int batchSize;

    @Value("${support.outbox.max-attempts:5}")
    private int maxAttempts;

    public OutboxDispatcher(
        OutboxEventRepository outboxRepository,
        ServiceBusPublisher serviceBusPublisher
    ) {
        this.outboxRepository = outboxRepository;
        this.serviceBusPublisher = serviceBusPublisher;
    }

    /**
     * Periodically process pending outbox events.
     * Scheduled to run every 5 seconds (configured in application.yml).
     */
    @Scheduled(fixedDelayString = "${support.outbox.poll-interval:PT5S}")
    @Transactional
    public void processOutboxEvents() {
        try {
            List<OutboxEvent> pendingEvents = outboxRepository
                .findUndispatchedEventsForUpdate(maxAttempts, batchSize);

            if (pendingEvents.isEmpty()) {
                return;
            }

            log.debug("Processing {} outbox events", pendingEvents.size());

            for (OutboxEvent event : pendingEvents) {
                try {
                    publishEvent(event);
                    event.markDispatched();
                    outboxRepository.save(event);
                    
                    log.debug("Successfully published event {} of type {}", 
                        event.getEventId(), event.getEventType());
                } catch (Exception e) {
                    log.error("Failed to publish event {} (attempt {})", 
                        event.getEventId(), event.getAttempt() + 1, e);
                    
                    event.recordError(e.getMessage());
                    outboxRepository.save(event);
                    
                    if (event.exceedsMaxAttempts(maxAttempts)) {
                        log.error("Event {} exceeded max attempts and moved to DLQ", 
                            event.getEventId());
                    }
                }
            }

            log.info("Processed {} outbox events", pendingEvents.size());
        } catch (Exception e) {
            log.error("Error in outbox dispatcher", e);
        }
    }

    /**
     * Publish a single event to Service Bus.
     */
    private void publishEvent(OutboxEvent event) {
        serviceBusPublisher.publish(
            event.getEventType(),
            event.getAggregateId(),
            event.getPayload()
        );
    }

    /**
     * Get count of events in dead letter queue (exceeded max attempts).
     */
    public long getDeadLetterQueueSize() {
        return outboxRepository.findDeadLetteredEvents(maxAttempts).size();
    }
}
