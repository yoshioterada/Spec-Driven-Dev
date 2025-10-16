package com.skishop.platform.authentication;

import com.skishop.platform.authentication.config.BlacklistProperties;
import com.skishop.platform.authentication.config.FeatureFlagProperties;
import com.skishop.platform.authentication.config.FidoProperties;
import com.skishop.platform.authentication.config.IdentityEventsProperties;
import com.skishop.platform.authentication.config.MfaProperties;
import com.skishop.platform.authentication.config.OutboxProperties;
import com.skishop.platform.authentication.config.SessionProperties;
import com.skishop.platform.authentication.config.TokenProperties;
import com.skishop.platform.authentication.config.provider.AzureEntraProviderProperties;
import com.skishop.platform.authentication.config.provider.JwksProperties;
import com.skishop.platform.authentication.config.provider.KeycloakProviderProperties;
import com.skishop.platform.authentication.config.provider.OAuthRuntimeProperties;
import com.skishop.platform.authentication.identity.provider.AuthProviderProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties({
    FeatureFlagProperties.class,
    TokenProperties.class,
    SessionProperties.class,
    OutboxProperties.class,
    BlacklistProperties.class,
    MfaProperties.class,
    FidoProperties.class,
    IdentityEventsProperties.class,
    AuthProviderProperties.class,
    AzureEntraProviderProperties.class,
    KeycloakProviderProperties.class,
    OAuthRuntimeProperties.class,
    JwksProperties.class})
public class AuthenticationServiceApplication {

    private static final Logger log = LoggerFactory.getLogger(AuthenticationServiceApplication.class);

    public static void main(String[] args) {
        var context = SpringApplication.run(AuthenticationServiceApplication.class, args);
        var featureFlags = context.getBean(FeatureFlagProperties.class);
        log.info("SAFE_AUTH_ENFORCEMENT feature flag enabled={} (Phase 1 bootstrap)",
                featureFlags.safeAuthEnforcement());
    }
}
