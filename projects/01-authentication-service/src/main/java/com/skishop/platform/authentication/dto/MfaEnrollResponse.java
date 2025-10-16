package com.skishop.platform.authentication.dto;

import com.skishop.platform.authentication.domain.model.MfaStatus;
import java.util.List;

public record MfaEnrollResponse(
        String methodId,
        String secret,
        String otpAuthUri,
        List<String> backupCodes,
        MfaStatus status,
        FidoRegistrationOptions fidoOptions) {
}
