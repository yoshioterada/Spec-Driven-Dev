package com.skishop.platform.authentication.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.util.StringUtils;

public record OAuthClientProperties(
    String tenantId,
    @NotBlank(message = "OAuth client id must be provided") String clientId,
        String clientSecret,
        @NotBlank(message = "OAuth scope must be configured") String scope,
        String tokenEndpoint,
        @NotNull(message = "OAuth connect timeout must be configured") Duration connectTimeout,
        @NotNull(message = "OAuth read timeout must be configured") Duration readTimeout,
        @NotNull(message = "OAuth retry settings must be configured") Retry retry) {

    public OAuthClientProperties {
        if (!StringUtils.hasText(tokenEndpoint) && !StringUtils.hasText(tenantId)) {
            throw new IllegalArgumentException(
                    "Either auth.oauth.token-endpoint or auth.oauth.tenant-id must be supplied");
        }

        if (connectTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative()) {
            throw new IllegalArgumentException("auth.oauth.connect-timeout must be a positive duration");
        }

        if (readTimeout == null || readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("auth.oauth.read-timeout must be a positive duration");
        }
    }

    public String resolvedTokenEndpoint() {
        if (StringUtils.hasText(tokenEndpoint)) {
            return tokenEndpoint;
        }
        return "https://login.microsoftonline.com/" + tenantId + "/oauth2/v2.0/token";
    }

    public boolean hasClientSecret() {
        return StringUtils.hasText(clientSecret);
    }

    public record Retry(
            @NotNull(message = "OAuth retry attempts must be configured") Integer maxAttempts,
            @NotNull(message = "OAuth retry initial backoff must be configured") Duration initialBackoff,
            @NotNull(message = "OAuth retry max backoff must be configured") Duration maxBackoff,
            double jitter) {

        public Retry {
            if (maxAttempts == null || maxAttempts < 0) {
                throw new IllegalArgumentException("auth.oauth.retry.max-attempts must be zero or greater");
            }

            if (initialBackoff == null || initialBackoff.isZero() || initialBackoff.isNegative()) {
                throw new IllegalArgumentException(
                        "auth.oauth.retry.initial-backoff must be a positive duration");
            }

            if (maxBackoff == null || maxBackoff.isZero() || maxBackoff.isNegative()) {
                throw new IllegalArgumentException(
                        "auth.oauth.retry.max-backoff must be a positive duration");
            }

            if (maxBackoff.compareTo(initialBackoff) < 0) {
                throw new IllegalArgumentException(
                        "auth.oauth.retry.max-backoff must be greater than or equal to initial-backoff");
            }

            if (jitter < 0 || jitter > 1) {
                throw new IllegalArgumentException("auth.oauth.retry.jitter must be between 0 and 1");
            }
        }
    }
}
