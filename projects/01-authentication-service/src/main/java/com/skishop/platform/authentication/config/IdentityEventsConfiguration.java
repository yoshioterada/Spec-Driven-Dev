package com.skishop.platform.authentication.config;

import com.azure.core.amqp.AmqpRetryMode;
import com.azure.core.amqp.AmqpRetryOptions;
import com.azure.core.credential.TokenCredential;
import com.azure.identity.DefaultAzureCredentialBuilder;
import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.azure.messaging.servicebus.ServiceBusProcessorClient;
import com.skishop.platform.authentication.messaging.IdentityUserEventErrorHandler;
import com.skishop.platform.authentication.messaging.IdentityUserEventMessageProcessor;
import java.time.Duration;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

@Configuration
@ConditionalOnProperty(prefix = "auth.identity-events", name = "enabled", havingValue = "true")
public class IdentityEventsConfiguration {

    private static final Logger log = LoggerFactory.getLogger(IdentityEventsConfiguration.class);

    @Bean(initMethod = "start", destroyMethod = "close")
    public ServiceBusProcessorClient identityUserEventsProcessor(
            IdentityEventsProperties properties,
            IdentityUserEventMessageProcessor messageProcessor,
            IdentityUserEventErrorHandler errorHandler) {
        Objects.requireNonNull(properties, "properties must not be null");
        ServiceBusClientBuilder builder = new ServiceBusClientBuilder()
                .retryOptions(retryOptions());

        if (StringUtils.hasText(properties.getConnectionString())) {
            builder.connectionString(properties.getConnectionString());
            log.info("Configuring inbound identity events processor using connection string override for topic {}",
                    properties.getTopicName());
        } else {
            if (!properties.isManagedIdentityEnabled()) {
                throw new IllegalStateException(
                        "Connection string must be provided when managed identity is disabled for identity events processor");
            }
            if (!StringUtils.hasText(properties.getFullyQualifiedNamespace())) {
                throw new IllegalStateException(
                        "Fully qualified namespace is required when using managed identity for identity events processor");
            }
            TokenCredential credential = new DefaultAzureCredentialBuilder().build();
            builder.credential(properties.getFullyQualifiedNamespace(), credential);
            log.info("Configuring inbound identity events processor using managed identity for namespace {} and subscription {}",
                    properties.getFullyQualifiedNamespace(), properties.getSubscriptionName());
        }

        return builder.processor()
                .topicName(properties.getTopicName())
                .subscriptionName(properties.getSubscriptionName())
                .processMessage(messageProcessor)
                .processError(errorHandler)
                .maxConcurrentCalls(properties.getMaxConcurrentCalls())
                .prefetchCount(properties.getPrefetchCount())
                .disableAutoComplete()
                .buildProcessorClient();
    }

    private AmqpRetryOptions retryOptions() {
        AmqpRetryOptions options = new AmqpRetryOptions();
        options.setMode(AmqpRetryMode.EXPONENTIAL);
        options.setDelay(Duration.ofMillis(200));
        options.setMaxDelay(Duration.ofSeconds(5));
        options.setMaxRetries(5);
        options.setTryTimeout(Duration.ofSeconds(15));
        return options;
    }
}
