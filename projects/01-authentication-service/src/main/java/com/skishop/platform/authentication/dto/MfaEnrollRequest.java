package com.skishop.platform.authentication.dto;

import com.skishop.platform.authentication.domain.model.MfaMethodType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record MfaEnrollRequest(
	@NotNull(message = "MFA method type is required") MfaMethodType methodType,
	@Valid FidoRegistrationStartRequest fido) {
}
