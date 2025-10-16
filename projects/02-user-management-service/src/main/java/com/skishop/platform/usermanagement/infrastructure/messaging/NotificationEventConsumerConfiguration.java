package com.skishop.platform.usermanagement.infrastructure.messaging;

import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.azure.messaging.servicebus.ServiceBusProcessorClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(NotificationBounceConsumerProperties.class)
public class NotificationEventConsumerConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(
            prefix = "azure.servicebus.notification-bounce",
            name = "enabled",
            havingValue = "true")
    ServiceBusProcessorClient notificationBounceProcessorClient(
            ServiceBusClientBuilder builder,
            NotificationBounceConsumerProperties properties,
            NotificationBounceMessageHandler handler) {
        ServiceBusProcessorClient client = builder
                .processor()
                .topicName(properties.getTopic())
                .subscriptionName(properties.getSubscription())
                .maxConcurrentCalls(properties.getMaxConcurrentCalls())
                .prefetchCount(properties.getPrefetchCount())
                .processMessage(handler::processMessage)
                .processError(handler::processError)
                .buildProcessorClient();
        client.start();
        return client;
    }
}
