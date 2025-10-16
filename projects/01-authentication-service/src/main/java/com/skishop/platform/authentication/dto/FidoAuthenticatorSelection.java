package com.skishop.platform.authentication.dto;

public record FidoAuthenticatorSelection(String authenticatorAttachment, boolean requireResidentKey,
                                          String residentKey, String userVerification) {
}
