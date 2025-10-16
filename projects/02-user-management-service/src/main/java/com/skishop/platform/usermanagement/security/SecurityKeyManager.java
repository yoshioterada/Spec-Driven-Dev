package com.skishop.platform.usermanagement.security;

import com.azure.core.exception.ResourceNotFoundException;
import com.azure.security.keyvault.secrets.SecretClient;
import com.azure.security.keyvault.secrets.models.KeyVaultSecret;
import com.skishop.platform.usermanagement.config.SecurityKeyProperties;
import com.skishop.platform.usermanagement.config.SecurityKeyProperties.KeySetProperties;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.lang.Nullable;
import org.springframework.util.StringUtils;

public class SecurityKeyManager {

    private final SecurityKeyProperties properties;
    @Nullable
    private final SecretClient secretClient;
    private final ConcurrentMap<String, KeyMaterial> encryptionCache = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, KeyMaterial> signingCache = new ConcurrentHashMap<>();

    public SecurityKeyManager(SecurityKeyProperties properties, @Nullable SecretClient secretClient) {
        this.properties = Objects.requireNonNull(properties);
        this.secretClient = secretClient;
    }

    public KeyMaterial getActiveEncryptionKey() {
        String keyId = requireKeyId(properties.getEncryption().getActiveKeyId(), "encryption");
        return getEncryptionKey(keyId);
    }

    public KeyMaterial getEncryptionKey(String keyId) {
        return resolveKey(keyId, properties.getEncryption(), encryptionCache, "encryption");
    }

    public KeyMaterial getActiveSigningKey() {
        String keyId = requireKeyId(properties.getSigning().getActiveKeyId(), "signing");
        return getSigningKey(keyId);
    }

    public KeyMaterial getSigningKey(String keyId) {
        return resolveKey(keyId, properties.getSigning(), signingCache, "signing");
    }

    private KeyMaterial resolveKey(
            String keyId,
            KeySetProperties keySet,
            ConcurrentMap<String, KeyMaterial> cache,
            String purpose) {
        Objects.requireNonNull(keyId, () -> purpose + " keyId must not be null");
        return cache.computeIfAbsent(keyId, id -> loadKeyMaterial(id, keySet, purpose));
    }

    private KeyMaterial loadKeyMaterial(String keyId, KeySetProperties keySet, String purpose) {
        String raw = locateLocalKey(keyId, keySet).orElseGet(() -> fetchFromVault(keyId));
        if (!StringUtils.hasText(raw)) {
            throw new IllegalStateException("No key material available for " + purpose + " key id " + keyId);
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(raw);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("Key material for id " + keyId + " is not valid Base64", ex);
        }
        if (decoded.length == 0) {
            throw new IllegalStateException("Key material for id " + keyId + " is empty");
        }
        return new KeyMaterial(keyId, decoded);
    }

    private Optional<String> locateLocalKey(String keyId, KeySetProperties keySet) {
        Map<String, String> entries = keySet.getLocalKeys();
        if (entries == null) {
            return Optional.empty();
        }
        String value = entries.get(keyId);
        return StringUtils.hasText(value) ? Optional.of(value) : Optional.empty();
    }

    private String fetchFromVault(String keyId) {
        if (secretClient == null || !properties.getVault().isEnabled()) {
            return null;
        }
        try {
            if (secretClient == null) {
                return null;
            }
            KeyVaultSecret secret = secretClient != null ? secretClient.getSecret(keyId) : null;
            return secret != null ? secret.getValue() : null;
        } catch (ResourceNotFoundException ex) {
            return null;
        }
    }

    private static String requireKeyId(@Nullable String keyId, String purpose) {
        if (!StringUtils.hasText(keyId)) {
            throw new IllegalStateException("Active " + purpose + " key id must be configured");
        }
        return keyId;
    }
}
