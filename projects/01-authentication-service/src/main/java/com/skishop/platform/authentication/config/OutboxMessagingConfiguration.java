package com.skishop.platform.authentication.config;

import com.azure.core.amqp.AmqpRetryMode;
import com.azure.core.amqp.AmqpRetryOptions;
import com.azure.core.credential.TokenCredential;
import com.azure.identity.DefaultAzureCredentialBuilder;
import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.azure.messaging.servicebus.ServiceBusSenderClient;
import java.time.Duration;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

@Configuration
@ConditionalOnProperty(prefix = "auth.outbox.service-bus", name = "enabled", havingValue = "true")
public class OutboxMessagingConfiguration {

    private static final Logger log = LoggerFactory.getLogger(OutboxMessagingConfiguration.class);

    @Bean(destroyMethod = "close")
    public ServiceBusSenderClient serviceBusSenderClient(OutboxProperties outboxProperties) {
        Objects.requireNonNull(outboxProperties, "outboxProperties must not be null");
        OutboxProperties.ServiceBusProperties sbProps = outboxProperties.getServiceBus();

        ServiceBusClientBuilder builder = new ServiceBusClientBuilder()
                .retryOptions(buildRetryOptions());

        if (StringUtils.hasText(sbProps.getConnectionString())) {
            log.info("Configuring Azure Service Bus sender using connection string override for topic {}",
                    sbProps.getTopicName());
            builder.connectionString(sbProps.getConnectionString());
        } else {
            if (!sbProps.isManagedIdentityEnabled()) {
                throw new IllegalStateException("Connection string must be provided when managed identity is disabled");
            }
            if (!StringUtils.hasText(sbProps.getFullyQualifiedNamespace())) {
                throw new IllegalStateException("Fully qualified namespace is required when using managed identity");
            }

            TokenCredential credential = new DefaultAzureCredentialBuilder()
                    .build();
            builder.credential(sbProps.getFullyQualifiedNamespace(), credential);
            log.info("Configuring Azure Service Bus sender using managed identity for namespace {} and topic {}",
                    sbProps.getFullyQualifiedNamespace(), sbProps.getTopicName());
        }

        return builder.sender()
                .topicName(sbProps.getTopicName())
                .buildClient();
    }

    private AmqpRetryOptions buildRetryOptions() {
        AmqpRetryOptions options = new AmqpRetryOptions();
        options.setMode(AmqpRetryMode.EXPONENTIAL);
        options.setTryTimeout(Duration.ofSeconds(15));
        options.setDelay(Duration.ofMillis(200));
        options.setMaxDelay(Duration.ofSeconds(5));
        options.setMaxRetries(5);
        return options;
    }
}
