package com.skishop.platform.authentication.oauth;

import jakarta.annotation.Nullable;

public record OAuthTokenResult(
        String accessToken,
        @Nullable String refreshToken,
        long expiresIn,
        String tokenType,
        @Nullable String scope,
        @Nullable String idToken,
        long extExpiresIn) {
}
