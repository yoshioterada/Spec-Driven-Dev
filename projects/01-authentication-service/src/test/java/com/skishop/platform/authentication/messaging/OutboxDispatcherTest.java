package com.skishop.platform.authentication.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.skishop.platform.authentication.config.OutboxProperties;
import com.skishop.platform.authentication.domain.model.OutboxEvent;
import com.skishop.platform.authentication.domain.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OutboxDispatcherTest {

    private static final Instant FIXED_NOW = Instant.parse("2024-02-10T12:30:15Z");

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private ServiceBusPublisher serviceBusPublisher;

    private OutboxProperties outboxProperties;

    private OutboxDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        outboxProperties = new OutboxProperties();
        outboxProperties.setBatchSize(2);
        outboxProperties.getServiceBus().setEnabled(true);
        Clock fixedClock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        dispatcher = new OutboxDispatcher(outboxEventRepository, serviceBusPublisher, outboxProperties, fixedClock);
    }

    @Test
    void shouldSkipDispatchWhenNoEventsPresent() {
        when(outboxEventRepository.lockNextBatch(anyInt())).thenReturn(List.of());

    dispatcher.doDispatch();

    verify(outboxEventRepository).lockNextBatch(outboxProperties.getBatchSize());
    verify(serviceBusPublisher, never()).publish(anyList());
    }

    @Test
    void shouldPublishAndMarkEventsWhenAvailable() {
        OutboxEvent first = event("01HAR3VQKT3W2X9B6AJ2N4PZ1Q", Instant.parse("2024-02-10T12:00:00Z"));
        OutboxEvent second = event("01HAR3VQKT3W2X9B6AJ2N4PZ1R", Instant.parse("2024-02-10T12:05:00Z"));
        List<OutboxEvent> events = List.of(first, second);
        when(outboxEventRepository.lockNextBatch(outboxProperties.getBatchSize())).thenReturn(events);

        dispatcher.doDispatch();

        verify(serviceBusPublisher).publish(events);
        assertThat(first.isPublished()).isTrue();
        assertThat(second.isPublished()).isTrue();
        assertThat(first.getPublishedAt()).isEqualTo(FIXED_NOW);
        assertThat(second.getPublishedAt()).isEqualTo(FIXED_NOW);
    }

    @Test
    void shouldNotMarkEventsWhenPublishFails() {
        OutboxEvent event = event("01HAR3VQKT3W2X9B6AJ2N4PZ1Q", Instant.parse("2024-02-10T12:00:00Z"));
        List<OutboxEvent> events = List.of(event);
        when(outboxEventRepository.lockNextBatch(outboxProperties.getBatchSize())).thenReturn(events);
        doThrow(new OutboxDispatchException("failed", new RuntimeException("boom")))
                .when(serviceBusPublisher)
                .publish(events);

        dispatcher.dispatch();

        verify(serviceBusPublisher).publish(events);
        assertThat(event.isPublished()).isFalse();
        assertThat(event.getPublishedAt()).isNull();
    }

    private OutboxEvent event(String id, Instant occurredAt) {
        OutboxEvent outboxEvent = new OutboxEvent();
        outboxEvent.setId(id);
        outboxEvent.setEventType("Identity.Session.Established");
        outboxEvent.setPayload("{\"sessionId\":\"" + id + "\"}");
        outboxEvent.setOccurredAt(occurredAt);
        outboxEvent.setTraceId("trace-" + id);
        return outboxEvent;
    }
}
