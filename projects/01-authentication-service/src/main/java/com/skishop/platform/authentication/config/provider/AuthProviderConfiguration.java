package com.skishop.platform.authentication.config.provider;

import com.skishop.platform.authentication.config.OAuthClientProperties;
import com.skishop.platform.authentication.identity.provider.AuthProviderResolver;
import com.skishop.platform.authentication.identity.provider.AuthProviderType;
import com.skishop.platform.authentication.identity.provider.IdentityProviderMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AuthProviderConfiguration {

    private static final Logger log = LoggerFactory.getLogger(AuthProviderConfiguration.class);

    @Bean
    public IdentityProviderMetadata identityProviderMetadata(AuthProviderResolver resolver,
            KeycloakProviderProperties keycloakProperties,
            AzureEntraProviderProperties azureProperties) {
    return switch (resolver.activeProvider()) {
        case KEYCLOAK -> new IdentityProviderMetadata(AuthProviderType.KEYCLOAK,
            keycloakProperties.issuerUri(),
            keycloakProperties.jwkSetUri(),
            resolveKeycloakOpenIdConfigurationUri(keycloakProperties.issuerUri()));
            case AZURE_ENTRA_ID -> new IdentityProviderMetadata(AuthProviderType.AZURE_ENTRA_ID,
                    azureProperties.issuerUri(),
                    azureProperties.jwkSetUri(),
                    azureProperties.openIdConfigurationUri());
        };
    }

    @Bean
    public OAuthClientProperties oauthClientProperties(AuthProviderResolver resolver,
            KeycloakProviderProperties keycloakProperties,
            AzureEntraProviderProperties azureProperties,
            OAuthRuntimeProperties runtimeProperties) {
        AuthProviderType provider = resolver.activeProvider();
        OAuthClientProperties properties = switch (provider) {
            case KEYCLOAK -> new OAuthClientProperties(
                    null,
                    keycloakProperties.clientId(),
                    keycloakProperties.clientSecret(),
                    keycloakProperties.scope(),
                    keycloakProperties.tokenEndpoint(),
                    runtimeProperties.connectTimeout(),
                    runtimeProperties.readTimeout(),
                    toRetry(runtimeProperties.retry()));
            case AZURE_ENTRA_ID -> new OAuthClientProperties(
                    azureProperties.tenantId(),
                    azureProperties.clientId(),
                    azureProperties.clientSecret(),
                    azureProperties.scope(),
                    azureProperties.resolvedTokenEndpoint(),
                    runtimeProperties.connectTimeout(),
                    runtimeProperties.readTimeout(),
                    toRetry(runtimeProperties.retry()));
        };

    log.info("Active authentication provider={} (clientId={}, tokenEndpoint={})",
        provider.canonicalName(),
        mask(properties.clientId()),
        properties.resolvedTokenEndpoint());
        return properties;
    }

    private OAuthClientProperties.Retry toRetry(OAuthRuntimeProperties.Retry retry) {
        return new OAuthClientProperties.Retry(retry.maxAttempts(), retry.initialBackoff(), retry.maxBackoff(),
                retry.jitter());
    }

    private String resolveKeycloakOpenIdConfigurationUri(String issuerUri) {
        String base = issuerUri.endsWith("/") ? issuerUri.substring(0, issuerUri.length() - 1) : issuerUri;
        return base + "/.well-known/openid-configuration";
    }

    private String mask(String value) {
        if (value == null || value.isBlank()) {
            return "<empty>";
        }
        if (value.length() <= 6) {
            return value.charAt(0) + "***";
        }
        return value.substring(0, 3) + "***" + value.substring(value.length() - 2);
    }
}
