package com.skishop.platform.authentication.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "auth.feature-flags")
public record FeatureFlagProperties(boolean safeAuthEnforcement) {
}
