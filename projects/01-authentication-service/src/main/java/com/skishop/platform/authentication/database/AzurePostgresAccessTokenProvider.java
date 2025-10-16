package com.skishop.platform.authentication.database;

import com.azure.core.credential.AccessToken;
import com.azure.core.credential.TokenCredential;
import com.azure.core.credential.TokenRequestContext;
import com.skishop.platform.authentication.config.database.ManagedIdentityDatabaseProperties;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AzurePostgresAccessTokenProvider {

    private static final Logger log = LoggerFactory.getLogger(AzurePostgresAccessTokenProvider.class);

    private final TokenCredential tokenCredential;
    private final ManagedIdentityDatabaseProperties properties;
    private final AtomicReference<AccessToken> cachedToken = new AtomicReference<>();

    public AzurePostgresAccessTokenProvider(
            TokenCredential tokenCredential, ManagedIdentityDatabaseProperties properties) {
        this.tokenCredential = Objects.requireNonNull(tokenCredential, "tokenCredential must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
    }

    public String getTokenValue() {
        AccessToken token = cachedToken.get();
        if (token == null || isExpired(token)) {
            synchronized (this) {
                token = cachedToken.get();
                if (token == null || isExpired(token)) {
                    token = requestNewToken();
                    cachedToken.set(token);
                }
            }
        }
        return token.getToken();
    }

    private AccessToken requestNewToken() {
        log.debug("Requesting new access token for Azure Database for PostgreSQL using scope {}", properties.getScope());
        var context = new TokenRequestContext().addScopes(properties.getScope());
        var tokenMono = tokenCredential.getToken(context);
        var token = tokenMono.block();
        if (token == null) {
            throw new IllegalStateException("Unable to obtain access token from managed identity");
        }
        log.info("Obtained managed identity access token for PostgreSQL; expires at {}", token.getExpiresAt());
        return token;
    }

    private boolean isExpired(AccessToken token) {
        OffsetDateTime expiresAt = token.getExpiresAt();
        if (expiresAt == null) {
            return true;
        }
        Instant refreshInstant = expiresAt.minus(properties.getTokenRefreshSkew()).toInstant();
        return Instant.now().isAfter(refreshInstant);
    }
}
