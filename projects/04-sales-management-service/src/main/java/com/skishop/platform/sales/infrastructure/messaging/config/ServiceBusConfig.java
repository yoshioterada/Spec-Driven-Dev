package com.skishop.platform.sales.infrastructure.messaging.config;

import com.azure.identity.DefaultAzureCredentialBuilder;
import com.azure.messaging.servicebus.ServiceBusClientBuilder;
import com.azure.messaging.servicebus.ServiceBusSenderClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Azure Service Bus configuration for event publishing.
 * Supports both connection string (local dev) and Managed Identity (production).
 */
@Configuration
public class ServiceBusConfig {
    
    @Value("${azure.servicebus.namespace:#{null}}")
    private String namespace;
    
    @Value("${azure.servicebus.connection-string:#{null}}")
    private String connectionString;
    
    @Value("${azure.servicebus.topic.order:domain.order.v1}")
    private String orderTopicName;
    
    @Bean
    @ConditionalOnProperty(
        value = {"azure.servicebus.namespace", "azure.servicebus.connection-string"}, 
        matchIfMissing = false
    )
    public ServiceBusSenderClient orderTopicSender() {
        ServiceBusClientBuilder builder = new ServiceBusClientBuilder();
        
        // Use connection string if provided (local development)
        if (connectionString != null && !connectionString.isEmpty()) {
            return builder
                .connectionString(connectionString)
                .sender()
                .topicName(orderTopicName)
                .buildClient();
        }
        
        // Use Managed Identity for production
        if (namespace != null && !namespace.isEmpty()) {
            String fullyQualifiedNamespace = namespace.endsWith(".servicebus.windows.net") 
                ? namespace 
                : namespace + ".servicebus.windows.net";
            
            return builder
                .credential(fullyQualifiedNamespace, new DefaultAzureCredentialBuilder().build())
                .sender()
                .topicName(orderTopicName)
                .buildClient();
        }
        
        throw new IllegalStateException(
            "Azure Service Bus configuration missing. " +
            "Provide either 'azure.servicebus.namespace' or 'azure.servicebus.connection-string'"
        );
    }
}
