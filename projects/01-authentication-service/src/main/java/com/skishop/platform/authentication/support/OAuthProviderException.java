package com.skishop.platform.authentication.support;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import org.springframework.http.HttpStatus;

public class OAuthProviderException extends RuntimeException {

    private final OAuthErrorType errorType;
    private final String providerTraceId;
    private final Duration retryAfter;

    public OAuthProviderException(OAuthErrorType errorType, String message, String providerTraceId, Duration retryAfter) {
        super(message);
        this.errorType = Objects.requireNonNull(errorType, "errorType must not be null");
        this.providerTraceId = providerTraceId;
        this.retryAfter = retryAfter;
    }

    public OAuthErrorType errorType() {
        return errorType;
    }

    public Optional<String> providerTraceId() {
        return Optional.ofNullable(providerTraceId);
    }

    public Optional<Duration> retryAfter() {
        return Optional.ofNullable(retryAfter);
    }

    public URI errorTypeUri() {
        return URI.create("https://errors.skishop.dev/" + errorType.errorCode());
    }

    public enum OAuthErrorType {
        INVALID_REQUEST(HttpStatus.BAD_REQUEST, "identity.auth.invalid_request", "Invalid session request"),
        INVALID_GRANT(HttpStatus.BAD_REQUEST, "identity.auth.invalid_grant", "Authorization grant is invalid or expired"),
        INVALID_CLIENT(HttpStatus.INTERNAL_SERVER_ERROR, "identity.auth.invalid_client", "Authentication provider credentials are invalid"),
        INTERACTION_REQUIRED(HttpStatus.UNAUTHORIZED, "identity.auth.interaction_required", "User interaction is required to continue authentication"),
        PROVIDER_ERROR(HttpStatus.BAD_GATEWAY, "identity.auth.provider_error", "Authentication provider returned an unexpected error"),
        PROVIDER_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "identity.auth.provider_unavailable", "Authentication provider is unavailable"),
        CONFIGURATION_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "identity.auth.configuration_error", "Authentication service is misconfigured");

        private final HttpStatus status;
        private final String errorCode;
        private final String defaultTitle;

        OAuthErrorType(HttpStatus status, String errorCode, String defaultTitle) {
            this.status = status;
            this.errorCode = errorCode;
            this.defaultTitle = defaultTitle;
        }

        public HttpStatus httpStatus() {
            return status;
        }

        public String errorCode() {
            return errorCode;
        }

        public String defaultTitle() {
            return defaultTitle;
        }
    }
}
