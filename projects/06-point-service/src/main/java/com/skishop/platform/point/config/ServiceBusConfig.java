package com.skishop.platform.point.config;

import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.azure.messaging.servicebus.ServiceBusProcessorClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configuration for Azure Service Bus consumers.
 * Implements resilient event processing with DLQ routing per spec §2.3.1.
 * Only activates when azure.servicebus.connection-string is provided.
 */
@Configuration
@ConditionalOnProperty(name = "azure.servicebus.connection-string")
public class ServiceBusConfig {

    private static final Logger logger = LoggerFactory.getLogger(ServiceBusConfig.class);

    @Value("${azure.servicebus.connection-string}")
    private String connectionString;

    @Value("${azure.servicebus.order-topic:domain.order.v1}")
    private String orderTopic;

    @Value("${azure.servicebus.payment-topic:domain.payment.v1}")
    private String paymentTopic;

    @Value("${azure.servicebus.cart-topic:domain.cart.v1}")
    private String cartTopic;

    @Value("${azure.servicebus.return-topic:domain.return.v1}")
    private String returnTopic;

    @Value("${azure.servicebus.campaign-topic:domain.campaign.v1}")
    private String campaignTopic;

    @Value("${azure.servicebus.feature-topic:domain.feature.v1}")
    private String featureTopic;

    @Value("${azure.servicebus.subscription-name:point-service}")
    private String subscriptionName;

    @Value("${azure.servicebus.max-concurrent-calls:5}")
    private int maxConcurrentCalls;

    /**
     * Creates a ServiceBusProcessorClient for order events.
     */
    @Bean
    public ServiceBusProcessorClient orderEventProcessor(OrderEventProcessor orderEventProcessor) {
        logger.info("Creating ServiceBusProcessorClient for order events topic: {}", orderTopic);
        
        return new ServiceBusClientBuilder()
            .connectionString(connectionString)
            .processor()
            .topicName(orderTopic)
            .subscriptionName(subscriptionName)
            .processMessage(orderEventProcessor::processOrderEvent)
            .processError(orderEventProcessor::processError)
            .maxConcurrentCalls(maxConcurrentCalls)
            .buildProcessorClient();
    }

    /**
     * Creates a ServiceBusProcessorClient for payment events.
     */
    @Bean
    public ServiceBusProcessorClient paymentEventProcessor(PaymentEventProcessor paymentEventProcessor) {
        logger.info("Creating ServiceBusProcessorClient for payment events topic: {}", paymentTopic);
        
        return new ServiceBusClientBuilder()
            .connectionString(connectionString)
            .processor()
            .topicName(paymentTopic)
            .subscriptionName(subscriptionName)
            .processMessage(paymentEventProcessor::processPaymentEvent)
            .processError(paymentEventProcessor::processError)
            .maxConcurrentCalls(maxConcurrentCalls)
            .buildProcessorClient();
    }

    /**
     * Creates a ServiceBusProcessorClient for cart events.
     */
    @Bean
    public ServiceBusProcessorClient cartEventProcessor(CartEventProcessor cartEventProcessor) {
        logger.info("Creating ServiceBusProcessorClient for cart events topic: {}", cartTopic);
        
        return new ServiceBusClientBuilder()
            .connectionString(connectionString)
            .processor()
            .topicName(cartTopic)
            .subscriptionName(subscriptionName)
            .processMessage(cartEventProcessor::processCartEvent)
            .processError(cartEventProcessor::processError)
            .maxConcurrentCalls(maxConcurrentCalls)
            .buildProcessorClient();
    }

    /**
     * Creates a ServiceBusProcessorClient for return events.
     */
    @Bean
    public ServiceBusProcessorClient returnEventProcessor(ReturnEventProcessor returnEventProcessor) {
        logger.info("Creating ServiceBusProcessorClient for return events topic: {}", returnTopic);
        
        return new ServiceBusClientBuilder()
            .connectionString(connectionString)
            .processor()
            .topicName(returnTopic)
            .subscriptionName(subscriptionName)
            .processMessage(returnEventProcessor::processReturnEvent)
            .processError(returnEventProcessor::processError)
            .maxConcurrentCalls(maxConcurrentCalls)
            .buildProcessorClient();
    }

    /**
     * Creates a ServiceBusProcessorClient for campaign events.
     */
    @Bean
    public ServiceBusProcessorClient campaignEventProcessor(CampaignEventProcessor campaignEventProcessor) {
        logger.info("Creating ServiceBusProcessorClient for campaign events topic: {}", campaignTopic);
        
        return new ServiceBusClientBuilder()
            .connectionString(connectionString)
            .processor()
            .topicName(campaignTopic)
            .subscriptionName(subscriptionName)
            .processMessage(campaignEventProcessor::processCampaignEvent)
            .processError(campaignEventProcessor::processError)
            .maxConcurrentCalls(maxConcurrentCalls)
            .buildProcessorClient();
    }

    /**
     * Creates a ServiceBusProcessorClient for feature flag events.
     */
    @Bean
    public ServiceBusProcessorClient featureFlagEventProcessor(FeatureFlagEventProcessor featureFlagEventProcessor) {
        logger.info("Creating ServiceBusProcessorClient for feature flag events topic: {}", featureTopic);
        
        return new ServiceBusClientBuilder()
            .connectionString(connectionString)
            .processor()
            .topicName(featureTopic)
            .subscriptionName(subscriptionName)
            .processMessage(featureFlagEventProcessor::processFeatureFlagEvent)
            .processError(featureFlagEventProcessor::processError)
            .maxConcurrentCalls(maxConcurrentCalls)
            .buildProcessorClient();
    }
}
