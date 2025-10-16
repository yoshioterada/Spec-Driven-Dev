package com.skishop.platform.usermanagement.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.util.StringUtils;

public class EncryptionService {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int GCM_TAG_LENGTH = 128;
    private static final int IV_LENGTH = 12;

    private final SecurityKeyManager keyManager;
    private final ObjectMapper objectMapper;
    private final SecureRandom secureRandom = new SecureRandom();

    public EncryptionService(SecurityKeyManager keyManager, ObjectMapper objectMapper) {
        this.keyManager = Objects.requireNonNull(keyManager);
        this.objectMapper = Objects.requireNonNull(objectMapper);
    }

    @PostConstruct
    void validateConfiguration() {
        keyManager.getActiveEncryptionKey();
    }

    public String encrypt(String value) {
        if (!StringUtils.hasText(value)) {
            return value;
        }
        KeyMaterial keyMaterial = keyManager.getActiveEncryptionKey();
        byte[] iv = new byte[IV_LENGTH];
        secureRandom.nextBytes(iv);

        byte[] cipherBytes = encryptInternal(value.getBytes(StandardCharsets.UTF_8), keyMaterial.keyBytes(), iv);
        EncryptionEnvelope envelope = new EncryptionEnvelope(
                keyMaterial.keyId(),
                Base64.getEncoder().encodeToString(iv),
                Base64.getEncoder().encodeToString(cipherBytes));
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize encryption envelope", ex);
        }
    }

    public String decrypt(String encryptedValue) {
        if (!StringUtils.hasText(encryptedValue)) {
            return encryptedValue;
        }
        EncryptionEnvelope envelope;
        try {
            envelope = objectMapper.readValue(encryptedValue, EncryptionEnvelope.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to parse encryption envelope", ex);
        }

        byte[] iv = Base64.getDecoder().decode(envelope.iv());
        byte[] cipherBytes = Base64.getDecoder().decode(envelope.cipherText());
        KeyMaterial keyMaterial = keyManager.getEncryptionKey(envelope.keyId());
        byte[] plainBytes = decryptInternal(cipherBytes, keyMaterial.keyBytes(), iv);
        return new String(plainBytes, StandardCharsets.UTF_8);
    }

    private byte[] encryptInternal(byte[] plainBytes, byte[] keyBytes, byte[] iv) {
        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new GCMParameterSpec(GCM_TAG_LENGTH, iv));
            return cipher.doFinal(plainBytes);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to encrypt value", ex);
        }
    }

    private byte[] decryptInternal(byte[] cipherBytes, byte[] keyBytes, byte[] iv) {
        try {
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new GCMParameterSpec(GCM_TAG_LENGTH, iv));
            return cipher.doFinal(cipherBytes);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to decrypt value", ex);
        }
    }

    private record EncryptionEnvelope(String keyId, String iv, String cipherText) {}
}
