package com.skishop.platform.authentication.support;

import com.skishop.platform.authentication.config.MfaProperties;
import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class MfaSecretCrypto {

    private static final Logger log = LoggerFactory.getLogger(MfaSecretCrypto.class);
    private static final String ALGORITHM = "AES";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_LENGTH_BITS = 128;
    private static final int IV_LENGTH_BYTES = 12;

    private final MfaProperties properties;
    private final SecureRandom secureRandom = new SecureRandom();
    private SecretKey secretKey;

    public MfaSecretCrypto(MfaProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void init() {
        byte[] keyBytes = properties.decodedEncryptionKey();
        if (keyBytes.length != 16 && keyBytes.length != 24 && keyBytes.length != 32) {
            throw new IllegalStateException("MFA encryption key must be 128, 192, or 256 bits");
        }
        this.secretKey = new SecretKeySpec(keyBytes, ALGORITHM);
    }

    public EncryptionResult encrypt(byte[] plainText) {
        try {
            byte[] iv = new byte[IV_LENGTH_BYTES];
            secureRandom.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));
            byte[] cipherBytes = cipher.doFinal(plainText);
            return new EncryptionResult(Base64.getEncoder().encodeToString(cipherBytes),
                    Base64.getEncoder().encodeToString(iv));
        } catch (GeneralSecurityException ex) {
            log.error("Failed to encrypt MFA secret: {}", ex.getMessage());
            throw new IllegalStateException("Unable to encrypt MFA secret", ex);
        }
    }

    public byte[] decrypt(String cipherTextBase64, String ivBase64) {
        try {
            byte[] cipherBytes = Base64.getDecoder().decode(cipherTextBase64);
            byte[] ivBytes = Base64.getDecoder().decode(ivBase64);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_LENGTH_BITS, ivBytes));
            return cipher.doFinal(cipherBytes);
        } catch (GeneralSecurityException ex) {
            log.error("Failed to decrypt MFA secret: {}", ex.getMessage());
            throw new IllegalStateException("Unable to decrypt MFA secret", ex);
        }
    }

    public EncryptionResult encrypt(String value) {
        return encrypt(value.getBytes(StandardCharsets.UTF_8));
    }

    public String decryptToString(String cipherTextBase64, String ivBase64) {
        return new String(decrypt(cipherTextBase64, ivBase64), StandardCharsets.UTF_8);
    }

    public record EncryptionResult(String cipherText, String initializationVector) {
    }
}
