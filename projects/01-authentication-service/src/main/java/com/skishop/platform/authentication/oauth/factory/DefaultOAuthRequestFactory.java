package com.skishop.platform.authentication.oauth.factory;

import com.skishop.platform.authentication.config.OAuthClientProperties;
import com.skishop.platform.authentication.identity.provider.AuthProviderResolver;
import com.skishop.platform.authentication.identity.provider.AuthProviderType;
import java.util.Objects;
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;

public class DefaultOAuthRequestFactory implements OAuthRequestFactory {

    private final OAuthClientProperties properties;
    private final AuthProviderResolver resolver;

    public DefaultOAuthRequestFactory(OAuthClientProperties properties, AuthProviderResolver resolver) {
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.resolver = Objects.requireNonNull(resolver, "resolver must not be null");
    }

    @Override
    public MultiValueMap<String, String> buildAuthorizationCodeRequest(String code, String codeVerifier,
            String redirectUri) {
        MultiValueMap<String, String> form = baseForm();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add(PkceParameterNames.CODE_VERIFIER, codeVerifier);
        form.add("redirect_uri", redirectUri);
        maybeIncludeScope(form);
        return form;
    }

    @Override
    public MultiValueMap<String, String> buildRefreshTokenRequest(String refreshToken) {
        MultiValueMap<String, String> form = baseForm();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", refreshToken);
        maybeIncludeScope(form);
        return form;
    }

    private MultiValueMap<String, String> baseForm() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", properties.clientId());
        if (shouldIncludeClientSecret()) {
            form.add("client_secret", properties.clientSecret());
        }
        return form;
    }

    private void maybeIncludeScope(MultiValueMap<String, String> form) {
        if (StringUtils.hasText(properties.scope())) {
            form.set("scope", properties.scope());
        }
    }

    private boolean shouldIncludeClientSecret() {
        if (!StringUtils.hasText(properties.clientSecret())) {
            return false;
        }
        // Azure confidential clients require the secret, whereas public client flows (PKCE-only) do not.
        // Keycloak deployments typically leverage confidential clients for server-side exchange as well.
        AuthProviderType provider = resolver.activeProvider();
        return provider == AuthProviderType.AZURE_ENTRA_ID || provider == AuthProviderType.KEYCLOAK;
    }
}
