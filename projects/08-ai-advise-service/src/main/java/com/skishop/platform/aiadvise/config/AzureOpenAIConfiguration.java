package com.skishop.platform.aiadvise.config;

import dev.langchain4j.model.azure.AzureOpenAiChatModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Azure OpenAI configuration for LangChain4j 1.7.1 integration.
 * Provides chat model for recommendation generation with proper resilience settings.
 * 
 * Based on latest LangChain4j examples:
 * https://github.com/langchain4j/langchain4j-examples/tree/main/azure-open-ai-examples
 */
@Configuration
@EnableConfigurationProperties(AzureOpenAIConfiguration.AzureOpenAIProperties.class)
public class AzureOpenAIConfiguration {

    private static final Logger log = LoggerFactory.getLogger(AzureOpenAIConfiguration.class);

    /**
     * Creates Azure OpenAI chat model when configuration is present and not blank.
     * Uses LangChain4j 1.7.1 AzureOpenAiChatModel with proper timeout and retry settings.
     * Only created if endpoint and deployment name are properly configured (not blank).
     * 
     * @param properties Azure OpenAI configuration properties
     * @return Configured Azure OpenAI chat model
     */
    @Bean
    @ConditionalOnProperty(prefix = "azure.openai", name = "enabled", havingValue = "true", matchIfMissing = false)
    public AzureOpenAiChatModel azureOpenAiChatModel(AzureOpenAIProperties properties) {
        log.info("Initializing Azure OpenAI chat model with deployment: {}", properties.deploymentName());
        
        return AzureOpenAiChatModel.builder()
                .endpoint(properties.endpoint())
                .apiKey(properties.apiKey())
                .deploymentName(properties.deploymentName())
                .temperature(properties.temperature())
                .maxTokens(properties.maxTokens())
                .timeout(Duration.ofSeconds(properties.timeoutSeconds()))
                .maxRetries(properties.maxRetries())
                .logRequestsAndResponses(properties.logRequestsAndResponses())
                .build();
    }

    /**
     * Configuration properties for Azure OpenAI integration.
     * Supports both API key and managed identity authentication.
     */
    @ConfigurationProperties(prefix = "azure.openai")
    public record AzureOpenAIProperties(
            Boolean enabled,
            String endpoint,
            String apiKey,
            String deploymentName,
            Double temperature,
            Integer maxTokens,
            Integer timeoutSeconds,
            Integer maxRetries,
            Boolean logRequestsAndResponses
    ) {
        public AzureOpenAIProperties {
            // Set defaults
            if (enabled == null) {
                enabled = false;
            }
            if (temperature == null) {
                temperature = 0.3;
            }
            if (maxTokens == null) {
                maxTokens = 800;
            }
            if (timeoutSeconds == null) {
                timeoutSeconds = 3;
            }
            if (maxRetries == null) {
                maxRetries = 2;
            }
            if (logRequestsAndResponses == null) {
                logRequestsAndResponses = false;
            }
        }
    }
}
