package com.skishop.platform.authentication.database;

import com.azure.core.credential.AccessToken;
import com.azure.core.credential.TokenCredential;
import com.azure.core.credential.TokenRequestContext;
import com.skishop.platform.authentication.config.database.ManagedIdentityDatabaseProperties;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;

class AzurePostgresAccessTokenProviderTest {

    private ManagedIdentityDatabaseProperties properties;

    @BeforeEach
    void setUp() {
        properties = new ManagedIdentityDatabaseProperties();
        properties.setEnabled(true);
        properties.setHost("pg.example.com");
        properties.setDatabase("auth_service");
        properties.setUser("authn-service-mi");
        properties.setTokenRefreshSkew(Duration.ofMinutes(1));
    }

    @Test
    void reusesCachedTokenWhileWithinRefreshWindow() {
        CountingCredential credential = new CountingCredential();
        credential.enqueue(new AccessToken("token-1", OffsetDateTime.now().plusMinutes(10)));

        AzurePostgresAccessTokenProvider provider = new AzurePostgresAccessTokenProvider(credential, properties);

        String first = provider.getTokenValue();
        String second = provider.getTokenValue();

        assertThat(first).isEqualTo("token-1");
        assertThat(second).isEqualTo("token-1");
        assertThat(credential.invocationCount()).isEqualTo(1);
    }

    @Test
    void refreshesTokenWhenApproachingExpiry() {
        CountingCredential credential = new CountingCredential();
        credential.enqueue(new AccessToken("token-short", OffsetDateTime.now().plusSeconds(30)));
        credential.enqueue(new AccessToken("token-long", OffsetDateTime.now().plusMinutes(5)));

        properties.setTokenRefreshSkew(Duration.ofSeconds(45));

        AzurePostgresAccessTokenProvider provider = new AzurePostgresAccessTokenProvider(credential, properties);

        String first = provider.getTokenValue();
        String second = provider.getTokenValue();

        assertThat(first).isEqualTo("token-short");
        assertThat(second).isEqualTo("token-long");
        assertThat(credential.invocationCount()).isEqualTo(2);
    }

    private static final class CountingCredential implements TokenCredential {

        private final Queue<AccessToken> tokens = new ArrayDeque<>();
        private final AtomicInteger calls = new AtomicInteger();

        void enqueue(AccessToken token) {
            tokens.add(token);
        }

        int invocationCount() {
            return calls.get();
        }

        @Override
        public Mono<AccessToken> getToken(TokenRequestContext request) {
            calls.incrementAndGet();
            AccessToken token = tokens.poll();
            if (token == null) {
                return Mono.error(new IllegalStateException("No tokens queued"));
            }
            return Mono.just(token);
        }
    }
}
