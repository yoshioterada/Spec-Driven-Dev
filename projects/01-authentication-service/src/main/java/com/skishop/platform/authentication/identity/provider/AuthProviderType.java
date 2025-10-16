package com.skishop.platform.authentication.identity.provider;

import java.util.Locale;

public enum AuthProviderType {
    KEYCLOAK("keycloak"),
    AZURE_ENTRA_ID("azureEntraID");

    private final String canonicalName;

    AuthProviderType(String canonicalName) {
        this.canonicalName = canonicalName;
    }

    public String canonicalName() {
        return canonicalName;
    }

    public static AuthProviderType from(String value) {
        if (value == null || value.isBlank()) {
            return KEYCLOAK;
        }
        String normalized = value.replace('-', '_').replace(" ", "")
                .toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "keycloak" -> KEYCLOAK;
            case "azureentra", "azureentra_id", "azureentraid", "azureentraidentity" -> AZURE_ENTRA_ID;
            default -> throw new IllegalArgumentException("Unsupported AUTH_PROVIDER value: " + value);
        };
    }
}
