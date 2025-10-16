package com.skishop.platform.authentication.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "auth.mfa.fido")
public record FidoProperties(
        @NotBlank(message = "FIDO RP ID must be configured") String rpId,
        @NotBlank(message = "FIDO RP name must be configured") String rpName,
        @Min(value = 16, message = "FIDO challenge length must be at least 16 bytes")
        @Max(value = 64, message = "FIDO challenge length must not exceed 64 bytes") int challengeLength,
        @DurationUnit(ChronoUnit.SECONDS) Duration registrationTimeout,
        @DurationUnit(ChronoUnit.SECONDS) Duration authenticationTimeout,
        @NotEmpty(message = "At least one allowed origin is required") List<String> allowedOrigins,
        @Valid @NotEmpty(message = "At least one allowed algorithm is required") List<Integer> allowedAlgorithms) {
}
