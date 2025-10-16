package com.skishop.platform.usermanagement.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.usermanagement.config.SecurityKeyProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EncryptionAndSigningServiceTest {

    private static final String ENCRYPTION_KEY_ID = "test-aes";
    private static final String SIGNING_KEY_ID = "test-hmac";
    private static final String ENCRYPTION_KEY_VALUE = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";
    private static final String SIGNING_KEY_VALUE = "c2lnbmluZy1zZWNyZXQtMDEyMzQ1Njc4OWFiY2RlZg==";

    private EncryptionService encryptionService;
    private EventSignatureService signatureService;

    @BeforeEach
    void setup() {
        SecurityKeyProperties properties = new SecurityKeyProperties();
        properties.getEncryption().setActiveKeyId(ENCRYPTION_KEY_ID);
        properties.getEncryption().getLocalKeys().put(ENCRYPTION_KEY_ID, ENCRYPTION_KEY_VALUE);
        properties.getSigning().setActiveKeyId(SIGNING_KEY_ID);
        properties.getSigning().getLocalKeys().put(SIGNING_KEY_ID, SIGNING_KEY_VALUE);

        SecurityKeyManager keyManager = new SecurityKeyManager(properties, null);
        encryptionService = new EncryptionService(keyManager, new ObjectMapper());
        signatureService = new EventSignatureService(keyManager);
    }

    @Test
    void encryptAndDecryptRoundTrip() {
        String cipherText = encryptionService.encrypt("sensitive-value");
        assertThat(cipherText).isNotEqualTo("sensitive-value");

        String decrypted = encryptionService.decrypt(cipherText);
        assertThat(decrypted).isEqualTo("sensitive-value");
    }

    @Test
    void signingUsesActiveKey() {
        EventSignatureService.SignatureEnvelope envelope = signatureService.sign("payload");
        assertThat(envelope.keyId()).isEqualTo(SIGNING_KEY_ID);
        assertThat(envelope.signature()).isNotBlank();
    }
}
