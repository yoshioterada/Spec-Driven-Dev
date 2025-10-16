package com.skishop.platform.usermanagement.infrastructure.messaging;

import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.azure.messaging.servicebus.ServiceBusException;
import com.azure.messaging.servicebus.ServiceBusMessage;
import com.azure.messaging.servicebus.ServiceBusSenderClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.domain.model.OutboxEvent;
import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;

class AzureServiceBusOutboxSendGateway implements OutboxSendGateway, DisposableBean {

    private static final Logger LOGGER = LoggerFactory.getLogger(AzureServiceBusOutboxSendGateway.class);

    private final ServiceBusClientBuilder clientBuilder;
    private final ObjectMapper objectMapper;
    private final Map<String, ServiceBusSenderClient> senderCache = new ConcurrentHashMap<>();
    private final Retry outboxRetry;
    private final CircuitBreaker outboxCircuitBreaker;
    private final Bulkhead outboxBulkhead;

    AzureServiceBusOutboxSendGateway(
            ServiceBusClientBuilder clientBuilder,
            ObjectMapper objectMapper,
            RetryRegistry retryRegistry,
            CircuitBreakerRegistry circuitBreakerRegistry,
            BulkheadRegistry bulkheadRegistry) {
        this.clientBuilder = Objects.requireNonNull(clientBuilder, "clientBuilder must not be null");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        this.outboxRetry = retryRegistry.retry("outbox-publish");
        this.outboxCircuitBreaker = circuitBreakerRegistry.circuitBreaker("outbox-publish");
        this.outboxBulkhead = bulkheadRegistry.bulkhead("outbox-publish");
    }

    @Override
    public void send(OutboxEvent event, String topic) throws Exception {
        ServiceBusSenderClient sender = senderCache.computeIfAbsent(topic, this::createSender);
        Supplier<Void> delegate = () -> {
            ServiceBusMessage message = buildMessage(event);
            sender.sendMessage(message);
            LOGGER.debug("Published outbox event {} to topic {}", event.getId(), topic);
            return null;
        };

        Supplier<Void> retryingSupplier = Retry.decorateSupplier(outboxRetry, delegate);
        Supplier<Void> circuitBreakingSupplier = CircuitBreaker.decorateSupplier(outboxCircuitBreaker, retryingSupplier);
        Supplier<Void> guardedSupplier = Bulkhead.decorateSupplier(outboxBulkhead, circuitBreakingSupplier);

        try {
            guardedSupplier.get();
        } catch (CallNotPermittedException ex) {
            LOGGER.error("Outbox publish short-circuited by circuit breaker for event {}", event.getId(), ex);
            throw ex;
        } catch (BulkheadFullException ex) {
            LOGGER.error("Outbox publish bulkhead saturated while sending event {}", event.getId(), ex);
            throw ex;
        } catch (ServiceBusException ex) {
            LOGGER.error("Service Bus publish failure for event {}", event.getId(), ex);
            throw ex;
        } catch (Exception ex) {
            ServiceBusException unwrapped = unwrapServiceBusException(ex);
            if (unwrapped != null) {
                LOGGER.error("Service Bus publish failure for event {}", event.getId(), unwrapped);
                throw unwrapped;
            }
            throw ex;
        }
    }

    private ServiceBusException unwrapServiceBusException(Throwable throwable) {
        Throwable cursor = throwable;
        while (cursor != null) {
            if (cursor instanceof ServiceBusException serviceBusException) {
                return serviceBusException;
            }
            cursor = cursor.getCause();
        }
        return null;
    }

    private ServiceBusSenderClient createSender(String topic) {
        LOGGER.info("Creating Service Bus sender for topic {}", topic);
        return clientBuilder.sender().topicName(topic).buildClient();
    }

    private ServiceBusMessage buildMessage(OutboxEvent event) {
        ServiceBusMessage message = new ServiceBusMessage(event.getPayload());
        message.setMessageId(event.getId());
        message.setContentType("application/json");
        message.setSubject(event.getEventType());
        message.getApplicationProperties().put("aggregateType", event.getAggregateType());
        message.getApplicationProperties().put("aggregateId", event.getAggregateId());
        message.getApplicationProperties().put("occurredAt", event.getOccurredAt().toString());
        message.getApplicationProperties().put("X-Event-Key-Id", event.getSignatureKeyId());
        message.getApplicationProperties().put("X-Event-Signature", event.getSignature());
        enrichWithEnvelopeMetadata(event, message);
        return message;
    }

    private void enrichWithEnvelopeMetadata(OutboxEvent event, ServiceBusMessage message) {
        addEnvelopeFields(event, message);
        addMetadataProperties(event, message);
    }

    private void addEnvelopeFields(OutboxEvent event, ServiceBusMessage message) {
        try {
            JsonNode envelope = objectMapper.readTree(event.getPayload());
            JsonNode correlationId = envelope.get("correlation_id");
            if (correlationId != null && !correlationId.asText().isBlank()) {
                message.setCorrelationId(correlationId.asText());
            }
            JsonNode traceId = envelope.get("trace_id");
            if (traceId != null && !traceId.asText().isBlank()) {
                message.getApplicationProperties().put("traceId", traceId.asText());
            }
            JsonNode schemaVersion = envelope.get("schema_version");
            if (schemaVersion != null && !schemaVersion.asText().isBlank()) {
                message.getApplicationProperties().put("schemaVersion", schemaVersion.asText());
            }
        } catch (Exception ex) {
            LOGGER.debug("Unable to enrich Service Bus message metadata for event {}", event.getId(), ex);
        }
    }

    private void addMetadataProperties(OutboxEvent event, ServiceBusMessage message) {
        String metadata = event.getMetadata();
        if (metadata == null || metadata.isBlank()) {
            return;
        }
        try {
            JsonNode node = objectMapper.readTree(metadata);
            // Iterate using fieldNames() to avoid deprecated fields() API
            for (var it = node.fieldNames(); it.hasNext(); ) {
                String key = it.next();
                if ("topic".equals(key)) {
                    continue;
                }
                JsonNode valueNode = node.get(key);
                if (valueNode != null) {
                    String value = valueNode.asText();
                    if (value != null && !value.isBlank()) {
                        message.getApplicationProperties().putIfAbsent(key, value);
                    }
                }
            }
        } catch (Exception ex) {
            LOGGER.debug("Unable to parse outbox metadata for event {}", event.getId(), ex);
        }
    }

    @Override
    public void destroy() {
        senderCache.values().forEach(ServiceBusSenderClient::close);
        senderCache.clear();
    }
}
