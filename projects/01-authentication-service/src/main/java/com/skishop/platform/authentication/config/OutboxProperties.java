package com.skishop.platform.authentication.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "auth.outbox")
public class OutboxProperties {

    @Min(1)
    @Max(500)
    private int batchSize = 100;

    private Duration dispatchInterval = Duration.ofSeconds(5);

    @Valid
    private final ServiceBusProperties serviceBus = new ServiceBusProperties();

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public Duration getDispatchInterval() {
        return dispatchInterval;
    }

    public void setDispatchInterval(Duration dispatchInterval) {
        this.dispatchInterval = dispatchInterval;
    }

    public ServiceBusProperties getServiceBus() {
        return serviceBus;
    }

    @Validated
    public static class ServiceBusProperties {

        private boolean enabled = false;

        @NotBlank
        private String topicName = "identity.sessions.v1";

        private String fullyQualifiedNamespace;

        private String connectionString;

        private boolean managedIdentityEnabled = true;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getTopicName() {
            return topicName;
        }

        public void setTopicName(String topicName) {
            this.topicName = topicName;
        }

        public String getFullyQualifiedNamespace() {
            return fullyQualifiedNamespace;
        }

        public void setFullyQualifiedNamespace(String fullyQualifiedNamespace) {
            this.fullyQualifiedNamespace = fullyQualifiedNamespace;
        }

        public String getConnectionString() {
            return connectionString;
        }

        public void setConnectionString(String connectionString) {
            this.connectionString = connectionString;
        }

        public boolean isManagedIdentityEnabled() {
            return managedIdentityEnabled;
        }

        public void setManagedIdentityEnabled(boolean managedIdentityEnabled) {
            this.managedIdentityEnabled = managedIdentityEnabled;
        }
    }
}
