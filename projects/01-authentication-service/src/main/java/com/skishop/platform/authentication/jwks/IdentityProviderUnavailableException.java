package com.skishop.platform.authentication.jwks;

import com.skishop.platform.authentication.identity.provider.AuthProviderType;

public class IdentityProviderUnavailableException extends RuntimeException {

    private final AuthProviderType providerType;

    public IdentityProviderUnavailableException(AuthProviderType providerType, String message, Throwable cause) {
        super(message, cause);
        this.providerType = providerType;
    }

    public AuthProviderType providerType() {
        return providerType;
    }
}
