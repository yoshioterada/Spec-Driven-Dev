package com.skishop.platform.authentication.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.time.temporal.ChronoUnit;

@Validated
@ConfigurationProperties(prefix = "auth.mfa")
public record MfaProperties(
        @NotBlank(message = "MFA issuer must be provided") String issuer,
        @Pattern(regexp = "^[A-Za-z0-9+/=]+$", message = "Encryption key must be Base64 encoded") String encryptionKey,
        @Min(value = 10, message = "Secret length must be at least 10 bytes")
        @Max(value = 64, message = "Secret length must not exceed 64 bytes") int secretLengthBytes,
        @Min(4) @Max(8) int totpDigits,
        @DurationUnit(ChronoUnit.SECONDS) Duration totpPeriod,
        @Min(0) @Max(2) int verificationWindow,
        @Min(4) @Max(12) int backupCodeLength,
        @Min(4) @Max(15) int backupCodeCount) {

    public byte[] decodedEncryptionKey() {
        return java.util.Base64.getDecoder().decode(encryptionKey);
    }
}
