package com.skishop.platform.inventory.application;

import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.azure.messaging.servicebus.ServiceBusErrorContext;
import com.azure.messaging.servicebus.ServiceBusProcessorClient;
import com.azure.messaging.servicebus.ServiceBusReceivedMessageContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.inventory.application.order.OrderCanceledEvent;
import com.skishop.platform.inventory.application.order.OrderCreatedEvent;
import com.skishop.platform.inventory.application.order.OrderShipmentPartiallyFulfilledEvent;
import com.skishop.platform.inventory.config.InventoryMessagingProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "inventory.messaging.enabled", havingValue = "true")
public class SalesEventListener {

    private static final Logger log = LoggerFactory.getLogger(SalesEventListener.class);

    private final InventoryMessagingProperties properties;
    private final ServiceBusProcessorClient processorClient;
    private final ObjectMapper objectMapper;
    private final OrderEventHandler handler;

    public SalesEventListener(
            InventoryMessagingProperties properties,
            ServiceBusClientBuilder clientBuilder,
            ObjectMapper objectMapper,
            OrderEventHandler handler) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.handler = handler;
        this.processorClient = clientBuilder
                .processor()
                .topicName(properties.getConsumer().getSalesTopic())
                .subscriptionName(properties.getConsumer().getSalesSubscription())
                .processMessage(this::handleMessage)
                .processError(this::handleError)
                .buildProcessorClient();
    }

    @PostConstruct
    void start() {
        log.info(
                "Starting sales event listener for topic={} subscription={}",
                properties.getConsumer().getSalesTopic(),
                properties.getConsumer().getSalesSubscription());
        processorClient.start();
    }

    @PreDestroy
    void stop() {
        log.info("Stopping sales event listener");
        processorClient.close();
    }

    private void handleMessage(ServiceBusReceivedMessageContext context) {
        try {
            JsonNode node = objectMapper.readTree(context.getMessage().getBody().toBytes());
            String type = node.path("type").asText();
            switch (type) {
                case "Order.Order.Created" -> handler.handleOrderCreated(objectMapper.treeToValue(node, OrderCreatedEvent.class));
                case "Order.Order.Canceled" -> handler.handleOrderCanceled(objectMapper.treeToValue(node, OrderCanceledEvent.class));
                case "Order.Order.ShipmentPartiallyFulfilled" -> handler.handleOrderShipmentPartiallyFulfilled(
                        objectMapper.treeToValue(node, OrderShipmentPartiallyFulfilledEvent.class));
                default -> log.debug("Ignoring unsupported order event type={}", type);
            }
        } catch (IOException ex) {
            log.error("Failed to deserialize sales event", ex);
            throw new IllegalStateException("Failed to deserialize sales event", ex);
        }
    }

    private void handleError(ServiceBusErrorContext context) {
        log.error(
                "Service Bus error for sales listener entity={} namespace={} cause={}",
                context.getEntityPath(),
                context.getFullyQualifiedNamespace(),
                context.getException());
    }
}
