package com.skishop.platform.cart.config;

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
 * Spec: §1.3 - Azure Service Bus Premium messaging infrastructure
 */
@Configuration
public class ServiceBusConfig {
    
    @Value("${azure.servicebus.namespace:#{null}}")
    private String namespace;
    
    @Value("${azure.servicebus.connection-string:#{null}}")
    private String connectionString;
    
    @Value("${azure.servicebus.topic.cart:cart.lifecycle.v1}")
    private String cartTopicName;
    
    @Value("${azure.servicebus.topic.payment:payment.lifecycle.v1}")
    private String paymentTopicName;
    
    /**
     * Creates a Service Bus sender client for cart lifecycle events.
     * Conditionally enabled when Service Bus is configured.
     */
    @Bean(name = "cartTopicSender")
    @ConditionalOnProperty(
        value = "azure.servicebus.enabled", 
        havingValue = "true",
        matchIfMissing = false
    )
    public ServiceBusSenderClient cartTopicSender() {
        return createSenderClient(cartTopicName);
    }
    
    /**
     * Creates a Service Bus sender client for payment lifecycle events.
     * Conditionally enabled when Service Bus is configured.
     */
    @Bean(name = "paymentTopicSender")
    @ConditionalOnProperty(
        value = "azure.servicebus.enabled", 
        havingValue = "true",
        matchIfMissing = false
    )
    public ServiceBusSenderClient paymentTopicSender() {
        return createSenderClient(paymentTopicName);
    }
    
    private ServiceBusSenderClient createSenderClient(String topicName) {
        ServiceBusClientBuilder builder = new ServiceBusClientBuilder();
        
        // Use connection string if provided (local development)
        if (connectionString != null && !connectionString.isEmpty()) {
            return builder
                .connectionString(connectionString)
                .sender()
                .topicName(topicName)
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
                .topicName(topicName)
                .buildClient();
        }
        
        throw new IllegalStateException(
            "Azure Service Bus configuration missing. " +
            "Provide either 'azure.servicebus.namespace' or 'azure.servicebus.connection-string'"
        );
    }
}
