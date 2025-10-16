package com.skishop.platform.usermanagement.config;

import com.azure.identity.DefaultAzureCredentialBuilder;
import com.azure.security.keyvault.secrets.SecretClient;
import com.azure.security.keyvault.secrets.SecretClientBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.security.EncryptionService;
import com.skishop.platform.usermanagement.security.EventSignatureService;
import com.skishop.platform.usermanagement.security.SecurityKeyManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

@Configuration
@EnableConfigurationProperties(SecurityKeyProperties.class)
public class SecurityKeyConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "security.keys.vault", name = "enabled", havingValue = "true")
    public SecretClient securityKeyVaultClient(SecurityKeyProperties properties) {
        String url = properties.getVault().getUrl();
        if (!StringUtils.hasText(url)) {
            throw new IllegalStateException("security.keys.vault.url must be configured when Key Vault is enabled");
        }
        return new SecretClientBuilder()
                .vaultUrl(url)
                .credential(new DefaultAzureCredentialBuilder().build())
                .buildClient();
    }

    @Bean
    public SecurityKeyManager securityKeyManager(
            SecurityKeyProperties properties, ObjectProvider<SecretClient> secretClientProvider) {
        return new SecurityKeyManager(properties, secretClientProvider.getIfAvailable());
    }

    @Bean
    public EncryptionService encryptionService(SecurityKeyManager keyManager, ObjectMapper objectMapper) {
        return new EncryptionService(keyManager, objectMapper);
    }

    @Bean
    public EventSignatureService eventSignatureService(SecurityKeyManager keyManager) {
        return new EventSignatureService(keyManager);
    }
}
