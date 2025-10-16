package com.skishop.platform.authentication.config.database;

import com.azure.identity.ManagedIdentityCredentialBuilder;
import com.skishop.platform.authentication.database.AzurePostgresAccessTokenProvider;
import com.skishop.platform.authentication.database.ManagedIdentityPostgresDataSource;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(value = "auth.database.managed-identity.enabled", havingValue = "true")
@EnableConfigurationProperties(ManagedIdentityDatabaseProperties.class)
public class ManagedIdentityDataSourceConfiguration {

    private static final Logger log = LoggerFactory.getLogger(ManagedIdentityDataSourceConfiguration.class);

    @Bean
    com.azure.core.credential.TokenCredential managedIdentityTokenCredential(
            ManagedIdentityDatabaseProperties properties) {
        var builder = new ManagedIdentityCredentialBuilder();
        if (properties.getManagedIdentityClientId() != null
                && !properties.getManagedIdentityClientId().isBlank()) {
            builder.clientId(properties.getManagedIdentityClientId());
        }
        log.info("Configuring Managed Identity credential for PostgreSQL (clientId provided: {})",
                properties.getManagedIdentityClientId() != null
                        && !properties.getManagedIdentityClientId().isBlank());
        return builder.build();
    }

    @Bean
    AzurePostgresAccessTokenProvider azurePostgresAccessTokenProvider(
            com.azure.core.credential.TokenCredential tokenCredential,
            ManagedIdentityDatabaseProperties properties) {
        return new AzurePostgresAccessTokenProvider(tokenCredential, properties);
    }

    @Bean
    DataSource dataSource(
            AzurePostgresAccessTokenProvider accessTokenProvider,
            ManagedIdentityDatabaseProperties properties) {
        ManagedIdentityPostgresDataSource delegate =
                new ManagedIdentityPostgresDataSource(accessTokenProvider, properties);

        HikariConfig config = new HikariConfig();
        config.setPoolName("auth-managed-identity-pool");
        config.setDataSource(delegate);
        config.setMaximumPoolSize(properties.getMaxPoolSize());
        config.setConnectionTimeout(properties.getConnectionTimeout().toMillis());
        config.setValidationTimeout(properties.getValidationTimeout().toMillis());
        config.setIdleTimeout(properties.getIdleTimeout().toMillis());
        config.setAutoCommit(true);

        log.info(
                "Initializing HikariDataSource for Azure PostgreSQL flexible server via managed identity. host={} database={} user={} sslMode={} poolSize={}",
                properties.getHost(),
                properties.getDatabase(),
                maskUser(properties.getUser()),
                properties.getSslMode(),
                properties.getMaxPoolSize());

        return new HikariDataSource(config);
    }

    private String maskUser(String user) {
        if (user.length() <= 3) {
            return "***";
        }
        return user.substring(0, Math.min(3, user.length())) + "***";
    }
}
