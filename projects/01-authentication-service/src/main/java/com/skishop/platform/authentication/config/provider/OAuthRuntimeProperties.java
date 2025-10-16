package com.skishop.platform.authentication.config.provider;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "auth.oauth.runtime")
public record OAuthRuntimeProperties(
        @NotNull(message = "OAuth connect timeout must be configured") Duration connectTimeout,
        @NotNull(message = "OAuth read timeout must be configured") Duration readTimeout,
        Retry retry) {

    public OAuthRuntimeProperties {
        if (connectTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()) {
            throw new IllegalArgumentException("auth.oauth.runtime.connect-timeout must be a positive duration");
        }
        if (readTimeout == null || readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("auth.oauth.runtime.read-timeout must be a positive duration");
        }
        if (retry == null) {
            throw new IllegalArgumentException("auth.oauth.runtime.retry must be configured");
        }
    }

    @Validated
    public record Retry(
            @NotNull(message = "OAuth retry attempts must be configured") Integer maxAttempts,
            @NotNull(message = "OAuth retry initial backoff must be configured") Duration initialBackoff,
            @NotNull(message = "OAuth retry max backoff must be configured") Duration maxBackoff,
            double jitter) {

        public Retry {
            if (maxAttempts == null || maxAttempts < 0) {
                throw new IllegalArgumentException(
                        "auth.oauth.runtime.retry.max-attempts must be zero or greater");
            }
            if (initialBackoff == null || initialBackoff.isZero() || initialBackoff.isNegative()) {
                throw new IllegalArgumentException(
                        "auth.oauth.runtime.retry.initial-backoff must be a positive duration");
            }
            if (maxBackoff == null || maxBackoff.isZero() || maxBackoff.isNegative()) {
                throw new IllegalArgumentException(
                        "auth.oauth.runtime.retry.max-backoff must be a positive duration");
            }
            if (maxBackoff.compareTo(initialBackoff) < 0) {
                throw new IllegalArgumentException(
                        "auth.oauth.runtime.retry.max-backoff must be greater than or equal to initial-backoff");
            }
            if (jitter < 0 || jitter > 1) {
                throw new IllegalArgumentException("auth.oauth.runtime.retry.jitter must be between 0 and 1");
            }
        }
    }
}
