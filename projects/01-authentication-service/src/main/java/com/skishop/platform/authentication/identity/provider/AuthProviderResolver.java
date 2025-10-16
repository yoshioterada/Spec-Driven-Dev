package com.skishop.platform.authentication.identity.provider;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class AuthProviderResolver {

    private static final Logger log = LoggerFactory.getLogger(AuthProviderResolver.class);

    private final AuthProviderProperties properties;

    public AuthProviderResolver(AuthProviderProperties properties) {
        this.properties = properties;
    }

    public AuthProviderType activeProvider() {
        AuthProviderType provider = AuthProviderType.from(properties.getProvider());
        if (log.isDebugEnabled()) {
            log.debug("Resolved authentication provider={} (raw value={})", provider.canonicalName(),
                    properties.getProvider());
        }
        return provider;
    }

    public boolean isKeycloak() {
        return activeProvider() == AuthProviderType.KEYCLOAK;
    }

    public boolean isAzureEntraId() {
        return activeProvider() == AuthProviderType.AZURE_ENTRA_ID;
    }
}
