package com.skishop.platform.authentication.oauth.factory;

import org.springframework.util.MultiValueMap;

public interface OAuthRequestFactory {

    MultiValueMap<String, String> buildAuthorizationCodeRequest(String code, String codeVerifier, String redirectUri);

    MultiValueMap<String, String> buildRefreshTokenRequest(String refreshToken);
}
