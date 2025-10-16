package com.skishop.platform.authentication.support;

import org.springframework.http.HttpStatus;

public enum MfaErrorCode {
    METHOD_ALREADY_ACTIVE(HttpStatus.CONFLICT, "MFA method already active"),
    METHOD_NOT_FOUND(HttpStatus.NOT_FOUND, "MFA method not found"),
    METHOD_UNSUPPORTED(HttpStatus.BAD_REQUEST, "Unsupported MFA method type"),
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "Invalid MFA request"),
    CHALLENGE_NOT_FOUND(HttpStatus.BAD_REQUEST, "FIDO challenge not found"),
    CHALLENGE_EXPIRED(HttpStatus.BAD_REQUEST, "FIDO challenge expired"),
    OTP_INVALID(HttpStatus.UNAUTHORIZED, "Invalid one-time passcode"),
    BACKUP_CODE_INVALID(HttpStatus.UNAUTHORIZED, "Invalid backup code"),
    METHOD_DISABLED(HttpStatus.BAD_REQUEST, "MFA method is disabled"),
    CREDENTIAL_CONFLICT(HttpStatus.CONFLICT, "MFA credential already registered"),
    ATTESTATION_INVALID(HttpStatus.UNAUTHORIZED, "Invalid FIDO attestation"),
    AUDIT_FAILURE(HttpStatus.INTERNAL_SERVER_ERROR, "MFA audit failure");

    private final HttpStatus status;
    private final String defaultTitle;

    MfaErrorCode(HttpStatus status, String defaultTitle) {
        this.status = status;
        this.defaultTitle = defaultTitle;
    }

    public HttpStatus status() {
        return status;
    }

    public String defaultTitle() {
        return defaultTitle;
    }
}
