package com.skishop.platform.authentication.config.database;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/**
 * Configuration settings for connecting to Azure Database for PostgreSQL using managed identity.
 */
@Validated
@ConfigurationProperties(prefix = "auth.database.managed-identity")
public class ManagedIdentityDatabaseProperties {

    private boolean enabled = false;

    private String host;

    @Min(1)
    @Max(65535)
    private int port = 5432;

    private String database;

    private String user;

    private String scope = "https://ossrdbms-aad.database.windows.net/.default";

    @Min(1)
    @Max(50)
    private int maxPoolSize = 10;

    private Duration connectionTimeout = Duration.ofSeconds(30);

    private Duration validationTimeout = Duration.ofSeconds(5);

    private Duration idleTimeout = Duration.ofMinutes(5);

    private Duration tokenRefreshSkew = Duration.ofMinutes(1);

    private String managedIdentityClientId;

    @NotBlank
    private String sslMode = "require";

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public String getDatabase() {
        return database;
    }

    public void setDatabase(String database) {
        this.database = database;
    }

    public String getUser() {
        return user;
    }

    public void setUser(String user) {
        this.user = user;
    }

    public String getScope() {
        return scope;
    }

    public void setScope(String scope) {
        if (StringUtils.hasText(scope)) {
            this.scope = scope;
        }
    }

    public int getMaxPoolSize() {
        return maxPoolSize;
    }

    public void setMaxPoolSize(int maxPoolSize) {
        this.maxPoolSize = maxPoolSize;
    }

    public Duration getConnectionTimeout() {
        return connectionTimeout;
    }

    public void setConnectionTimeout(Duration connectionTimeout) {
        if (connectionTimeout != null) {
            this.connectionTimeout = connectionTimeout;
        }
    }

    public Duration getValidationTimeout() {
        return validationTimeout;
    }

    public void setValidationTimeout(Duration validationTimeout) {
        if (validationTimeout != null) {
            this.validationTimeout = validationTimeout;
        }
    }

    public Duration getIdleTimeout() {
        return idleTimeout;
    }

    public void setIdleTimeout(Duration idleTimeout) {
        if (idleTimeout != null) {
            this.idleTimeout = idleTimeout;
        }
    }

    public Duration getTokenRefreshSkew() {
        return tokenRefreshSkew;
    }

    public void setTokenRefreshSkew(Duration tokenRefreshSkew) {
        if (tokenRefreshSkew != null) {
            this.tokenRefreshSkew = tokenRefreshSkew;
        }
    }

    public String getManagedIdentityClientId() {
        return managedIdentityClientId;
    }

    public void setManagedIdentityClientId(String managedIdentityClientId) {
        this.managedIdentityClientId = managedIdentityClientId;
    }

    public String getSslMode() {
        return sslMode;
    }

    public void setSslMode(String sslMode) {
        if (StringUtils.hasText(sslMode)) {
            this.sslMode = sslMode;
        }
    }

    @AssertTrue(message = "host, database, and user must be provided when managed identity database access is enabled")
    public boolean isConfigurationValid() {
        if (!enabled) {
            return true;
        }
        return StringUtils.hasText(host) && StringUtils.hasText(database) && StringUtils.hasText(user);
    }
}
