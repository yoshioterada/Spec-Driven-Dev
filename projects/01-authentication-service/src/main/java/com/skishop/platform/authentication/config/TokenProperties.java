package com.skishop.platform.authentication.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "auth.token")
public record TokenProperties(
        @Min(5) @Max(30) int accessTtlMinutes,
        @Min(7) @Max(30) int refreshTtlDays) {
}
