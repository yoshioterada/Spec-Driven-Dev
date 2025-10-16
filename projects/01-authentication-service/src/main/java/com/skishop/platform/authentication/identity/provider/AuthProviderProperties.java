package com.skishop.platform.authentication.identity.provider;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "auth.identity")
public class AuthProviderProperties {

    private static final String DEFAULT_PROVIDER = "keycloak";

    @NotBlank
    private String provider = DEFAULT_PROVIDER;

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }
}
