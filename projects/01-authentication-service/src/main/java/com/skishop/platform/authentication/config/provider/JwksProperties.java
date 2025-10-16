package com.skishop.platform.authentication.config.provider;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "auth.identity.jwks")
public record JwksProperties(
        @NotNull(message = "JWKS cache ttl must be configured") Duration cacheTtl,
        @NotNull(message = "JWKS stale ttl must be configured") Duration staleTtl,
        @NotNull(message = "JWKS connect timeout must be configured") Duration connectTimeout,
        @NotNull(message = "JWKS read timeout must be configured") Duration readTimeout) {

    public JwksProperties {
        if (cacheTtl == null || cacheTtl.isNegative() || cacheTtl.isZero()) {
            throw new IllegalArgumentException("auth.identity.jwks.cache-ttl must be positive");
        }
        if (staleTtl == null || staleTtl.isNegative() || staleTtl.isZero()) {
            throw new IllegalArgumentException("auth.identity.jwks.stale-ttl must be positive");
        }
        if (connectTimeout == null || connectTimeout.isNegative() || connectTimeout.isZero()) {
            throw new IllegalArgumentException("auth.identity.jwks.connect-timeout must be positive");
        }
        if (readTimeout == null || readTimeout.isNegative() || readTimeout.isZero()) {
            throw new IllegalArgumentException("auth.identity.jwks.read-timeout must be positive");
        }
    }
}
