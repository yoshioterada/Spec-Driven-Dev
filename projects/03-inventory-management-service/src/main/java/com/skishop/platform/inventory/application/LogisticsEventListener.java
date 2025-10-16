package com.skishop.platform.inventory.application;

import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.azure.messaging.servicebus.ServiceBusErrorContext;
import com.azure.messaging.servicebus.ServiceBusProcessorClient;
import com.azure.messaging.servicebus.ServiceBusReceivedMessageContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.inventory.application.delivery.DeliveryShipmentDeliveredEvent;
import com.skishop.platform.inventory.application.returns.ReturnRmaCreatedEvent;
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
public class LogisticsEventListener {

    private static final Logger log = LoggerFactory.getLogger(LogisticsEventListener.class);

    private final InventoryMessagingProperties properties;
    private final ObjectMapper objectMapper;
    private final FulfillmentEventHandler fulfillmentEventHandler;
    private final ServiceBusProcessorClient deliveryProcessor;
    private final ServiceBusProcessorClient returnsProcessor;

    public LogisticsEventListener(
            InventoryMessagingProperties properties,
            ServiceBusClientBuilder clientBuilder,
            ObjectMapper objectMapper,
            FulfillmentEventHandler fulfillmentEventHandler) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.fulfillmentEventHandler = fulfillmentEventHandler;
        this.deliveryProcessor = clientBuilder
                .processor()
                .topicName(properties.getConsumer().getDeliveryTopic())
                .subscriptionName(properties.getConsumer().getDeliverySubscription())
                .processMessage(this::handleDelivery)
                .processError(this::handleError)
                .buildProcessorClient();
        this.returnsProcessor = clientBuilder
                .processor()
                .topicName(properties.getConsumer().getReturnsTopic())
                .subscriptionName(properties.getConsumer().getReturnsSubscription())
                .processMessage(this::handleReturn)
                .processError(this::handleError)
                .buildProcessorClient();
    }

    @PostConstruct
    void start() {
        log.info(
                "Starting logistics event listeners for delivery topic={} and returns topic={}",
                properties.getConsumer().getDeliveryTopic(),
                properties.getConsumer().getReturnsTopic());
        deliveryProcessor.start();
        returnsProcessor.start();
    }

    @PreDestroy
    void stop() {
        log.info("Stopping logistics event listeners");
        deliveryProcessor.close();
        returnsProcessor.close();
    }

    private void handleDelivery(ServiceBusReceivedMessageContext context) {
        try {
            JsonNode node = objectMapper.readTree(context.getMessage().getBody().toBytes());
            String type = node.path("type").asText();
            if ("Delivery.Shipment.Delivered".equals(type)) {
                fulfillmentEventHandler.handleShipmentDelivered(objectMapper.treeToValue(
                        node, DeliveryShipmentDeliveredEvent.class));
            } else {
                log.debug("Ignoring delivery event type={}", type);
            }
        } catch (IOException ex) {
            log.error("Failed to deserialize delivery event", ex);
            throw new IllegalStateException("Failed to deserialize delivery event", ex);
        }
    }

    private void handleReturn(ServiceBusReceivedMessageContext context) {
        try {
            JsonNode node = objectMapper.readTree(context.getMessage().getBody().toBytes());
            String type = node.path("type").asText();
            if ("Return.RMA.Created".equals(type)) {
                fulfillmentEventHandler.handleReturnCreated(objectMapper.treeToValue(
                        node, ReturnRmaCreatedEvent.class));
            } else {
                log.debug("Ignoring returns event type={}", type);
            }
        } catch (IOException ex) {
            log.error("Failed to deserialize returns event", ex);
            throw new IllegalStateException("Failed to deserialize returns event", ex);
        }
    }

    private void handleError(ServiceBusErrorContext context) {
        log.error(
                "Service Bus error for logistics listener entity={} namespace={} cause={}",
                context.getEntityPath(),
                context.getFullyQualifiedNamespace(),
                context.getException());
    }
}
