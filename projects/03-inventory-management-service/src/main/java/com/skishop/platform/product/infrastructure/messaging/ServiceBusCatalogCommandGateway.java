package com.skishop.platform.product.infrastructure.messaging;

import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.azure.messaging.servicebus.ServiceBusMessage;
import com.azure.messaging.servicebus.ServiceBusSenderClient;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.inventory.config.InventoryMessagingProperties;
import com.skishop.platform.product.application.model.ProductCatalogCommand;
import com.skishop.platform.product.application.port.out.CatalogCommandGateway;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ServiceBusCatalogCommandGateway implements CatalogCommandGateway {

    private static final Logger log = LoggerFactory.getLogger(ServiceBusCatalogCommandGateway.class);

    private final ServiceBusSenderClient senderClient;
    private final ObjectMapper objectMapper;

    public ServiceBusCatalogCommandGateway(
            ServiceBusClientBuilder clientBuilder,
            InventoryMessagingProperties messagingProperties,
            ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        String queueName = messagingProperties.getCommand().getCatalogQueue();
        this.senderClient = clientBuilder.sender().queueName(queueName).buildClient();
    }

    @Override
    public void send(ProductCatalogCommand command) {
        try {
            String payload = objectMapper.writeValueAsString(command);
            ServiceBusMessage message = new ServiceBusMessage(payload);
            message.setContentType("application/json");
            message.getApplicationProperties().put("commandType", command.commandType().name());
            senderClient.sendMessage(message);
            log.debug("Sent catalog command type={} productId={} sku={}", command.commandType(), command.productId(), command.sku());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize product catalog command", ex);
        }
    }

    @PreDestroy
    public void close() {
        senderClient.close();
    }
}
