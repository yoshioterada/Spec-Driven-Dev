package com.skishop.platform.authentication.identity.provider;

public record IdentityProviderMetadata(
        AuthProviderType providerType,
        String issuerUri,
        String jwkSetUri,
        String openIdConfigurationUri) {
}
