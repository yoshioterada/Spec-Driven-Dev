package com.skishop.platform.inventory.application;

import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.azure.messaging.servicebus.ServiceBusErrorContext;
import com.azure.messaging.servicebus.ServiceBusProcessorClient;
import com.azure.messaging.servicebus.ServiceBusReceivedMessageContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.inventory.application.catalog.CatalogProductPublishedEvent;
import com.skishop.platform.inventory.application.catalog.CatalogProductUpdatedEvent;
import com.skishop.platform.inventory.config.InventoryMessagingProperties;
import com.skishop.platform.product.infrastructure.sync.ProductCatalogSyncProcessor;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import com.azure.messaging.servicebus.models.DeadLetterOptions;

@Component
@ConditionalOnProperty(name = "inventory.messaging.enabled", havingValue = "true")
public class CatalogEventListener {

    private static final Logger log = LoggerFactory.getLogger(CatalogEventListener.class);

    private final InventoryMessagingProperties messagingProperties;
    private final CatalogIngestionService ingestionService;
    private final ObjectMapper objectMapper;
    private final ServiceBusProcessorClient processorClient;
    private final ObjectProvider<ProductCatalogSyncProcessor> productCatalogSyncProcessorProvider;
    private final Counter eventSuccessCounter;
    private final Counter eventFailureCounter;
    private final Counter eventDlqCounter;

    public CatalogEventListener(
            InventoryMessagingProperties messagingProperties,
            CatalogIngestionService ingestionService,
            ObjectMapper objectMapper,
            ServiceBusClientBuilder clientBuilder,
            ObjectProvider<ProductCatalogSyncProcessor> productCatalogSyncProcessorProvider,
            MeterRegistry meterRegistry) {
        this.messagingProperties = messagingProperties;
        this.ingestionService = ingestionService;
        this.objectMapper = objectMapper;
        this.productCatalogSyncProcessorProvider = productCatalogSyncProcessorProvider;
        this.eventSuccessCounter = meterRegistry.counter("inventory.product.sync.events.success.count");
        this.eventFailureCounter = meterRegistry.counter("inventory.product.sync.events.failure.count");
        this.eventDlqCounter = meterRegistry.counter("inventory.product.sync.events.dlq.count");
        this.processorClient = clientBuilder
                .processor()
                .topicName(messagingProperties.getConsumer().getCatalogTopic())
                .subscriptionName(messagingProperties.getConsumer().getCatalogSubscription())
                .processMessage(this::handleMessage)
                .processError(this::handleError)
                .buildProcessorClient();
    }

    @PostConstruct
    void start() {
        log.info(
                "Starting catalog event processor for topic={} subscription={}",
                messagingProperties.getConsumer().getCatalogTopic(),
                messagingProperties.getConsumer().getCatalogSubscription());
        processorClient.start();
    }

    @PreDestroy
    void stop() {
        log.info("Stopping catalog event processor");
        processorClient.close();
    }

    private void handleMessage(ServiceBusReceivedMessageContext context) {
        try {
            byte[] body = context.getMessage().getBody().toBytes();
            JsonNode node = objectMapper.readTree(body);
            String type = node.path("type").asText();
            if ("Catalog.Product.Published".equals(type)) {
                CatalogProductPublishedEvent event = objectMapper.treeToValue(node, CatalogProductPublishedEvent.class);
                ingestionService.ingestPublished(event);
                productCatalogSyncProcessorProvider.ifAvailable(processor -> processor.process(node));
                eventSuccessCounter.increment();
            } else if ("Catalog.Product.Updated".equals(type)) {
                CatalogProductUpdatedEvent event = objectMapper.treeToValue(node, CatalogProductUpdatedEvent.class);
                ingestionService.ingestUpdated(event);
                productCatalogSyncProcessorProvider.ifAvailable(processor -> processor.process(node));
                eventSuccessCounter.increment();
            } else {
                log.debug("Ignoring unsupported catalog event type={}", type);
                eventSuccessCounter.increment();
            }
        } catch (Exception ex) {
            eventFailureCounter.increment();
            log.error("Failed to process catalog event", ex);
            deadLetterMessage(context, ex);
        }
    }

    private void handleError(ServiceBusErrorContext context) {
        log.error(
                "Service Bus processor error for entity={} namespace={}",
                context.getEntityPath(),
                context.getFullyQualifiedNamespace(),
                context.getException());
        eventFailureCounter.increment();
    }

    private void deadLetterMessage(ServiceBusReceivedMessageContext context, Exception ex) {
        try {
            DeadLetterOptions options = new DeadLetterOptions()
                    .setDeadLetterReason("ProductSyncFailure")
                    .setDeadLetterErrorDescription(truncate(ex.getMessage(), 250));
            context.deadLetter(options);
            eventDlqCounter.increment();
        } catch (Exception deadLetterEx) {
            log.error("Failed to dead-letter catalog event", deadLetterEx);
            throw new IllegalStateException("Failed to dead-letter catalog event", deadLetterEx);
        }
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
