package com.skishop.platform.authentication.messaging;

import com.azure.messaging.servicebus.ServiceBusMessage;
import com.azure.messaging.servicebus.ServiceBusSenderClient;
import com.skishop.platform.authentication.domain.model.OutboxEvent;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "auth.outbox.service-bus", name = "enabled", havingValue = "true")
public class ServiceBusPublisher {

    private static final Logger log = LoggerFactory.getLogger(ServiceBusPublisher.class);
    private static final String EVENT_PRODUCER = "authentication-service";
    private static final String EVENT_SCHEMA_VERSION = "1.0";

    private final ServiceBusSenderClient senderClient;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;
    private final Bulkhead bulkhead;

    public ServiceBusPublisher(ServiceBusSenderClient senderClient,
            @Qualifier("serviceBusCircuitBreaker") CircuitBreaker circuitBreaker,
            @Qualifier("serviceBusRetry") Retry retry,
            @Qualifier("serviceBusBulkhead") Bulkhead bulkhead) {
        this.senderClient = Objects.requireNonNull(senderClient, "senderClient must not be null");
        this.circuitBreaker = Objects.requireNonNull(circuitBreaker, "circuitBreaker must not be null");
        this.retry = Objects.requireNonNull(retry, "retry must not be null");
        this.bulkhead = Objects.requireNonNull(bulkhead, "bulkhead must not be null");
    }

    public void publish(List<OutboxEvent> events) {
        Objects.requireNonNull(events, "events must not be null");
        if (events.isEmpty()) {
            log.debug("No outbox events to publish in this cycle");
            return;
        }

        List<ServiceBusMessage> messages = new ArrayList<>(events.size());
        for (OutboxEvent event : events) {
            messages.add(toMessage(event));
        }

    Runnable sendMessages = () -> senderClient.sendMessages(messages);
    Runnable bulkheadGuarded = Bulkhead.decorateRunnable(bulkhead, sendMessages);
    Runnable circuitProtected = CircuitBreaker.decorateRunnable(circuitBreaker, bulkheadGuarded);
    Runnable decoratedSend = Retry.decorateRunnable(retry, circuitProtected);

        try {
            decoratedSend.run();
            log.info("Published {} outbox events to Azure Service Bus entity {}", messages.size(),
                    senderClient.getEntityPath());
        } catch (CallNotPermittedException ex) {
            log.warn("Service Bus circuit breaker is open for entity {}", senderClient.getEntityPath(), ex);
            throw new OutboxDispatchException("Service Bus circuit breaker is open", ex);
        } catch (BulkheadFullException ex) {
            log.warn("Service Bus bulkhead exhausted permits for entity {}", senderClient.getEntityPath(), ex);
            throw new OutboxDispatchException("Service Bus publisher concurrency limit reached", ex);
        } catch (RuntimeException ex) {
            log.error("Failed to publish {} outbox event(s) to Azure Service Bus entity {}", events.size(),
                    senderClient.getEntityPath(), ex);
            throw new OutboxDispatchException("Failed to publish events to Azure Service Bus", ex);
        }
    }

    private ServiceBusMessage toMessage(OutboxEvent event) {
        ServiceBusMessage message = new ServiceBusMessage(event.getPayload());
        message.setMessageId(event.getId());
        message.setSubject(event.getEventType());
        message.setContentType("application/json");
        if (event.getCorrelationId() != null) {
            message.setCorrelationId(event.getCorrelationId());
        }
        if (event.getTraceId() != null) {
            message.getApplicationProperties().put("trace_id", event.getTraceId());
        }
        message.getApplicationProperties().put("occurred_at", event.getOccurredAt().toString());
        message.getApplicationProperties().put("event_id", event.getId());
        message.getApplicationProperties().put("event_type", event.getEventType());
        message.getApplicationProperties().put("producer", EVENT_PRODUCER);
        message.getApplicationProperties().put("schema_version", EVENT_SCHEMA_VERSION);
        return message;
    }
}
