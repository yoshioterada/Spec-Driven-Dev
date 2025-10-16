package com.skishop.platform.usermanagement.infrastructure.messaging;

import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.azure.messaging.servicebus.ServiceBusProcessorClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SessionActivityConsumerProperties.class)
public class SessionActivityConsumerConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "azure.servicebus.session-activity", name = "enabled", havingValue = "true")
    ServiceBusProcessorClient sessionActivityProcessorClient(
            ServiceBusClientBuilder builder,
            SessionActivityConsumerProperties properties,
            SessionActivityMessageHandler handler) {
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
