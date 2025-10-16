package com.skishop.platform.inventory.application;

import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.azure.messaging.servicebus.ServiceBusMessage;
import com.azure.messaging.servicebus.ServiceBusSenderClient;
import com.skishop.platform.inventory.config.InventoryMessagingProperties;
import jakarta.annotation.PreDestroy;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "inventory.messaging.enabled", havingValue = "true")
public class ServiceBusInventoryEventPublisher implements InventoryEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(ServiceBusInventoryEventPublisher.class);

    private final InventoryMessagingProperties properties;
    private final Map<EventChannel, ServiceBusSenderClient> channelSenders = new EnumMap<>(EventChannel.class);

    public ServiceBusInventoryEventPublisher(ServiceBusClientBuilder clientBuilder, InventoryMessagingProperties properties) {
        this.properties = properties;
    channelSenders.put(
        EventChannel.RESERVATION,
        clientBuilder.sender().topicName(properties.getTopicReservation()).buildClient());
    channelSenders.put(
        EventChannel.STOCK,
        clientBuilder.sender().topicName(properties.getTopicStock()).buildClient());
    channelSenders.put(
        EventChannel.PRODUCT,
        clientBuilder.sender().topicName(properties.getTopicProduct()).buildClient());
    }

    @Override
    public void publish(String eventType, String payload, String traceId) {
        EventChannel channel = channelForEvent(eventType);
        ServiceBusSenderClient senderClient = channelSenders.get(channel);
        if (senderClient == null) {
            throw new IllegalStateException("No Service Bus sender configured for channel " + channel);
        }
        ServiceBusMessage message = new ServiceBusMessage(payload);
        message.setContentType("application/json");
        message.getApplicationProperties().put("eventType", eventType);
        if (traceId != null) {
            message.getApplicationProperties().put("traceId", traceId);
        }
        if (properties.getProducerNamespace() != null) {
            message.getApplicationProperties().put("producer", properties.getProducerNamespace());
        }
        senderClient.sendMessage(message);
        log.debug("Published event type={} traceId={} to channel={}", eventType, traceId, channel);
    }

    @PreDestroy
    public void close() {
        channelSenders.values().stream().filter(Objects::nonNull).forEach(ServiceBusSenderClient::close);
    }

    private EventChannel channelForEvent(String eventType) {
        if (eventType == null) {
            return EventChannel.STOCK;
        }
        if (eventType.startsWith("Inventory.Stock.Reservation") || eventType.startsWith("Inventory.Stock.Reserved")
                || eventType.startsWith("Inventory.Stock.Confirmed")
                || eventType.startsWith("Inventory.Stock.Released")) {
            return EventChannel.RESERVATION;
        }
        if (eventType.startsWith("Inventory.Product.")) {
            return EventChannel.PRODUCT;
        }
        return EventChannel.STOCK;
    }

    private enum EventChannel {
        RESERVATION,
        STOCK,
        PRODUCT
    }
}
