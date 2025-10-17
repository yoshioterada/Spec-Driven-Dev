package com.skishop.platform.point.messaging;

import com.skishop.platform.point.domain.model.OutboxEvent;
import com.skishop.platform.point.domain.model.OutboxStatus;
import com.skishop.platform.point.domain.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class OutboxDispatcher {

    private static final Logger logger = LoggerFactory.getLogger(OutboxDispatcher.class);
    private static final int BATCH_SIZE = 100;
    private static final int MAX_RETRIES = 5;

    private final OutboxEventRepository outboxRepository;
    private final EventPublisher eventPublisher;

    public OutboxDispatcher(OutboxEventRepository outboxRepository, EventPublisher eventPublisher) {
        this.outboxRepository = outboxRepository;
        this.eventPublisher = eventPublisher;
    }

    @Scheduled(fixedDelayString = "${loyalty.outbox.dispatch-interval-ms:5000}")
    @Transactional
    public void dispatchPendingEvents() {
        List<OutboxEvent> pendingEvents = outboxRepository.findByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING);
        
        if (pendingEvents.isEmpty()) {
            return;
        }

        logger.info("Dispatching {} pending outbox events", pendingEvents.size());

        int processed = 0;
        int failed = 0;

        for (OutboxEvent event : pendingEvents) {
            if (processed >= BATCH_SIZE) {
                break;
            }

            try {
                if (event.getRetryCount() >= MAX_RETRIES) {
                    logger.error("Event {} exceeded max retries, marking as failed", event.getId());
                    event.markFailed("Max retries exceeded");
                    outboxRepository.save(event);
                    failed++;
                    continue;
                }

                eventPublisher.publish(event);
                event.markPublished();
                outboxRepository.save(event);
                processed++;
            } catch (Exception e) {
                logger.error("Failed to publish event {}: {}", event.getId(), e.getMessage(), e);
                event.markFailed(e.getMessage());
                outboxRepository.save(event);
                failed++;
            }
        }

        logger.info("Outbox dispatch completed: {} processed, {} failed", processed, failed);
    }
}
