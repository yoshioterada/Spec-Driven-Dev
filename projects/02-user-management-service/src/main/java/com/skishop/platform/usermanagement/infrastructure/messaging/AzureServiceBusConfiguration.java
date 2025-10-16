package com.skishop.platform.usermanagement.infrastructure.messaging;

import com.azure.core.credential.TokenCredential;
import com.azure.identity.DefaultAzureCredentialBuilder;
import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

@Configuration
@EnableConfigurationProperties(AzureServiceBusProperties.class)
public class AzureServiceBusConfiguration {

    @Bean
    @ConditionalOnMissingBean
    TokenCredential tokenCredential() {
        return new DefaultAzureCredentialBuilder().build();
    }

    @Bean
    @ConditionalOnProperty(prefix = "azure.servicebus", name = "enabled", havingValue = "true", matchIfMissing = true)
    ServiceBusClientBuilder serviceBusClientBuilder(
            AzureServiceBusProperties properties, TokenCredential tokenCredential) {
        ServiceBusClientBuilder builder = new ServiceBusClientBuilder();
        if (StringUtils.hasText(properties.getConnectionString())) {
            builder.connectionString(properties.getConnectionString());
        } else {
            if (!StringUtils.hasText(properties.getFullyQualifiedNamespace())) {
                throw new IllegalStateException(
                        "azure.servicebus.fully-qualified-namespace must be configured when connection-string is absent");
            }
            builder.credential(properties.getFullyQualifiedNamespace(), tokenCredential);
        }
        return builder;
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "azure.servicebus.publisher",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true)
    OutboxSendGateway azureOutboxSendGateway(
        ServiceBusClientBuilder builder,
        AzureServiceBusProperties properties,
        ObjectMapper objectMapper,
        RetryRegistry retryRegistry,
        CircuitBreakerRegistry circuitBreakerRegistry,
        BulkheadRegistry bulkheadRegistry) {
    return new AzureServiceBusOutboxSendGateway(
        builder, objectMapper, retryRegistry, circuitBreakerRegistry, bulkheadRegistry);
    }

    @Bean
    @ConditionalOnMissingBean(OutboxSendGateway.class)
    OutboxSendGateway noopOutboxSendGateway() {
        return new NoopOutboxSendGateway();
    }
}
