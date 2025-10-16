package com.skishop.platform.authentication.config.provider;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "auth.identity.keycloak")
public record KeycloakProviderProperties(
        @NotBlank(message = "Keycloak issuer URI must be provided") String issuerUri,
        @NotBlank(message = "Keycloak JWKS URI must be provided") String jwkSetUri,
        @NotBlank(message = "Keycloak client id must be provided") String clientId,
        String clientSecret,
        @NotBlank(message = "Keycloak scope must be provided") String scope,
        @NotBlank(message = "Keycloak token endpoint must be provided") String tokenEndpoint) {
}
