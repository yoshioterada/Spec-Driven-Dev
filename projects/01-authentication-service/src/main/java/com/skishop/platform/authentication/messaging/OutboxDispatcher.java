package com.skishop.platform.authentication.messaging;

import com.skishop.platform.authentication.config.OutboxProperties;
import com.skishop.platform.authentication.domain.model.OutboxEvent;
import com.skishop.platform.authentication.domain.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(prefix = "auth.outbox.service-bus", name = "enabled", havingValue = "true")
public class OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);

    private final OutboxEventRepository outboxEventRepository;
    private final ServiceBusPublisher serviceBusPublisher;
    private final OutboxProperties outboxProperties;
    private final Clock clock;

    public OutboxDispatcher(OutboxEventRepository outboxEventRepository,
                            ServiceBusPublisher serviceBusPublisher,
                            OutboxProperties outboxProperties) {
        this(outboxEventRepository, serviceBusPublisher, outboxProperties, Clock.systemUTC());
    }

    OutboxDispatcher(OutboxEventRepository outboxEventRepository,
                     ServiceBusPublisher serviceBusPublisher,
                     OutboxProperties outboxProperties,
                     Clock clock) {
        this.outboxEventRepository = Objects.requireNonNull(outboxEventRepository,
                "outboxEventRepository must not be null");
        this.serviceBusPublisher = Objects.requireNonNull(serviceBusPublisher,
                "serviceBusPublisher must not be null");
        this.outboxProperties = Objects.requireNonNull(outboxProperties,
                "outboxProperties must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Scheduled(fixedDelayString = "#{@outboxProperties.dispatchInterval.toMillis()}")
    @Transactional
    public void dispatch() {
        try {
            doDispatch();
        } catch (OutboxDispatchException ex) {
            log.warn("Outbox dispatch failed", ex);
        }
    }

    void doDispatch() {
        int batchSize = outboxProperties.getBatchSize();
        List<OutboxEvent> events = outboxEventRepository.lockNextBatch(batchSize);
        if (events.isEmpty()) {
            log.debug("No outbox events available for dispatch");
            return;
        }

        serviceBusPublisher.publish(events);

        Instant publishedAt = Instant.now(clock);
        events.forEach(event -> event.markPublished(publishedAt));
        log.info("Marked {} outbox event(s) as published at {}", events.size(), publishedAt);
    }
}
