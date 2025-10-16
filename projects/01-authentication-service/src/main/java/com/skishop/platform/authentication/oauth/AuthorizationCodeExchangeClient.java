package com.skishop.platform.authentication.oauth;

public interface AuthorizationCodeExchangeClient {

    OAuthTokenResult exchangeAuthorizationCode(String code, String codeVerifier, String redirectUri);

    OAuthTokenResult refreshToken(String refreshToken);
}
