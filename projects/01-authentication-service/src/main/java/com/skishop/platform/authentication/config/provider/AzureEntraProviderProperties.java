package com.skishop.platform.authentication.config.provider;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import org.springframework.util.StringUtils;

@Validated
@ConfigurationProperties(prefix = "auth.identity.azure")
public class AzureEntraProviderProperties {

    @NotBlank(message = "Azure Entra tenant id must be provided")
    private String tenantId;

    @NotBlank(message = "Azure Entra client id must be provided")
    private String clientId;

    private String clientSecret;

    @NotBlank(message = "Azure Entra scope must be provided")
    private String scope;

    private String tokenEndpoint;

    @NotBlank(message = "Azure Entra issuer URI must be provided")
    private String issuerUri;

    private String jwkSetUri;

    public String tenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public String clientId() {
        return clientId;
    }

    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String clientSecret() {
        return clientSecret;
    }

    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String scope() {
        return scope;
    }

    public void setScope(String scope) {
        this.scope = scope;
    }

    public String tokenEndpoint() {
        return tokenEndpoint;
    }

    public void setTokenEndpoint(String tokenEndpoint) {
        this.tokenEndpoint = tokenEndpoint;
    }

    public String issuerUri() {
        return issuerUri;
    }

    public void setIssuerUri(String issuerUri) {
        this.issuerUri = issuerUri;
    }

    public String jwkSetUri() {
        return StringUtils.hasText(jwkSetUri) ? jwkSetUri : defaultJwkSetUri();
    }

    public void setJwkSetUri(String jwkSetUri) {
        this.jwkSetUri = jwkSetUri;
    }

    public String resolvedTokenEndpoint() {
        if (StringUtils.hasText(tokenEndpoint)) {
            return tokenEndpoint;
        }
        return "https://login.microsoftonline.com/" + tenantId + "/oauth2/v2.0/token";
    }

    public String openIdConfigurationUri() {
        String baseIssuer = issuerUri.endsWith("/") ? issuerUri.substring(0, issuerUri.length() - 1) : issuerUri;
        return baseIssuer + "/.well-known/openid-configuration";
    }

    private String defaultJwkSetUri() {
        return "https://login.microsoftonline.com/" + tenantId + "/discovery/v2.0/keys";
    }
}
