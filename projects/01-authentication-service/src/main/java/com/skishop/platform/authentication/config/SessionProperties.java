package com.skishop.platform.authentication.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "auth.session")
public record SessionProperties(@Min(1) @Max(10) int maxActivePerUser) {
}
