package com.skishop.platform.authentication.support;

import java.util.Map;
import java.util.Optional;

public class MfaOperationException extends RuntimeException {

    private final MfaErrorCode errorCode;
    private final transient Map<String, Object> attributes;

    public MfaOperationException(MfaErrorCode errorCode, String message) {
        this(errorCode, message, null, null);
    }

    public MfaOperationException(MfaErrorCode errorCode, String message, Throwable cause) {
        this(errorCode, message, cause, null);
    }

    public MfaOperationException(MfaErrorCode errorCode, String message, Throwable cause,
            Map<String, Object> attributes) {
        super(message, cause);
        this.errorCode = errorCode;
        this.attributes = attributes;
    }

    public MfaErrorCode errorCode() {
        return errorCode;
    }

    public Optional<Map<String, Object>> attributes() {
        return Optional.ofNullable(attributes);
    }
}
