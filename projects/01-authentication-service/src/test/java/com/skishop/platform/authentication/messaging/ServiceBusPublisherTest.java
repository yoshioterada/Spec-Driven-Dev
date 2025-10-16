package com.skishop.platform.authentication.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.azure.messaging.servicebus.ServiceBusMessage;
import com.azure.messaging.servicebus.ServiceBusSenderClient;
import com.skishop.platform.authentication.domain.model.OutboxEvent;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ServiceBusPublisherTest {

    @Mock
    private ServiceBusSenderClient senderClient;

    private ServiceBusPublisher publisher;
    private CircuitBreaker circuitBreaker;
    private Bulkhead bulkhead;

    @BeforeEach
    void setUp() {
        circuitBreaker = CircuitBreaker.of("service-bus-test",
                CircuitBreakerConfig.custom()
                        .failureRateThreshold(50)
                        .slidingWindowSize(2)
                        .minimumNumberOfCalls(1)
                        .waitDurationInOpenState(Duration.ofSeconds(1))
                        .build());
        Retry retry = Retry.of("service-bus-test",
                RetryConfig.custom()
                        .maxAttempts(1)
                        .build());
        bulkhead = Bulkhead.of("service-bus-test",
                BulkheadConfig.custom()
                        .maxConcurrentCalls(1)
                        .maxWaitDuration(Duration.ZERO)
                        .build());

        publisher = new ServiceBusPublisher(senderClient, circuitBreaker, retry, bulkhead);
        when(senderClient.getEntityPath()).thenReturn("auth.outbox.topic");
    }

    @Test
    void shouldPublishMessagesWithEnvelopeMetadata() {
        OutboxEvent event = new OutboxEvent();
        event.setId("01HAR3VQKT3W2X9B6AJ2N4PZ1Q");
        event.setEventType("Identity.Session.Established");
        event.setPayload("{\"sessionId\":\"01HAR3VQKT3W2X9B6AJ2N4PZ1Q\"}");
        event.setOccurredAt(Instant.parse("2024-01-01T00:00:00Z"));
        event.setCorrelationId("corr-123");
        event.setTraceId("trace-456");

        publisher.publish(List.of(event));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<ServiceBusMessage>> captor = ArgumentCaptor.forClass(Iterable.class);
        verify(senderClient).sendMessages(captor.capture());

        List<ServiceBusMessage> messages = StreamSupport.stream(captor.getValue().spliterator(), false)
                .toList();
        assertThat(messages).hasSize(1);
        ServiceBusMessage message = messages.get(0);

        assertThat(message.getMessageId()).isEqualTo(event.getId());
        assertThat(message.getSubject()).isEqualTo(event.getEventType());
        assertThat(message.getContentType()).isEqualTo("application/json");
        assertThat(new String(message.getBody().toBytes(), StandardCharsets.UTF_8))
                .isEqualTo(event.getPayload());
        assertThat(message.getCorrelationId()).isEqualTo(event.getCorrelationId());
        assertThat(message.getApplicationProperties())
                .containsEntry("occurred_at", event.getOccurredAt().toString())
                .containsEntry("event_id", event.getId())
                .containsEntry("event_type", event.getEventType())
                .containsEntry("producer", "authentication-service")
                .containsEntry("schema_version", "1.0");
        assertThat(message.getApplicationProperties().get("trace_id")).isEqualTo(event.getTraceId());
    }

    @Test
    void shouldWrapExceptionsInOutboxDispatchException() {
        OutboxEvent event = new OutboxEvent();
        event.setId("01HAR3VQKT3W2X9B6AJ2N4PZ1Q");
        event.setEventType("Identity.Session.Established");
        event.setPayload("{\"sessionId\":\"01HAR3VQKT3W2X9B6AJ2N4PZ1Q\"}");
        event.setOccurredAt(Instant.parse("2024-01-01T00:00:00Z"));

        doThrow(new RuntimeException("boom"))
                .when(senderClient)
                .sendMessages(any(Iterable.class));

        List<OutboxEvent> events = List.of(event);
        assertThatThrownBy(() -> publisher.publish(events))
                .isInstanceOf(OutboxDispatchException.class)
                .hasMessageContaining("Failed to publish events to Azure Service Bus")
                .hasCauseInstanceOf(RuntimeException.class);
    }
    @Test
    void shouldWrapCircuitBreakerOpenAsOutboxDispatchException() {
        circuitBreaker.transitionToOpenState();

        OutboxEvent event = new OutboxEvent();
        event.setId("01HAR3VQKT3W2X9B6AJ2N4PZ1Q");
        event.setEventType("Identity.Session.Established");
        event.setPayload("{\"sessionId\":\"01HAR3VQKT3W2X9B6AJ2N4PZ1Q\"}");
        event.setOccurredAt(Instant.parse("2024-01-01T00:00:00Z"));

        List<OutboxEvent> events = List.of(event);
        assertThatThrownBy(() -> publisher.publish(events))
                .isInstanceOf(OutboxDispatchException.class)
                .hasMessageContaining("Service Bus circuit breaker is open")
                .hasCauseInstanceOf(CallNotPermittedException.class);

        verify(senderClient, never()).sendMessages(any(Iterable.class));
    }
    @Test
    void shouldWrapBulkheadRejectionAsOutboxDispatchException() {
        // exhaust the only available permit
        boolean acquired = bulkhead.tryAcquirePermission();
        assertThat(acquired).isTrue();

        OutboxEvent event = new OutboxEvent();
        event.setId("01HAR3VQKT3W2X9B6AJ2N4PZ1Q");
        event.setEventType("Identity.Session.Established");
        event.setPayload("{\"sessionId\":\"01HAR3VQKT3W2X9B6AJ2N4PZ1Q\"}");
        event.setOccurredAt(Instant.parse("2024-01-01T00:00:00Z"));

        List<OutboxEvent> events = List.of(event);
        try {
            assertThatThrownBy(() -> publisher.publish(events))
                    .isInstanceOf(OutboxDispatchException.class)
                    .hasMessageContaining("Service Bus publisher concurrency limit reached")
                    .hasCauseInstanceOf(BulkheadFullException.class);
        } finally {
            bulkhead.releasePermission();
        }

        verify(senderClient, never()).sendMessages(any(Iterable.class));
    }
}
