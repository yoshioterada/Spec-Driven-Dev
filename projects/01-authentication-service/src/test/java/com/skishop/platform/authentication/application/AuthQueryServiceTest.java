package com.skishop.platform.authentication.application;

import com.skishop.platform.authentication.domain.model.AuthSession;
import com.skishop.platform.authentication.domain.repository.SessionRepository;
import com.skishop.platform.authentication.dto.SessionCollection;
import com.skishop.platform.authentication.dto.TokenIntrospectionResponse;
import com.skishop.platform.authentication.support.RedisTokenSafetyService;
import com.skishop.platform.authentication.support.TokenHash;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthQueryServiceTest {

    @Mock
    private SessionRepository sessionRepository;

    @Mock
    private RedisTokenSafetyService tokenSafetyService;

    @Mock
    private JwtDecoder jwtDecoder;

    private AuthQueryService authQueryService;

    @BeforeEach
    void setUp() {
        TokenHash tokenHash = new TokenHash();
        authQueryService = new AuthQueryService(sessionRepository, tokenSafetyService, tokenHash, jwtDecoder);
    }

    @Test
    void shouldReturnActiveSessionsForUser() {
        AuthSession active = new AuthSession();
        active.setId("01HAR3VQKT3W2X9B6AJ2N4PZ1Q");
        active.setUserId("user-1");
        active.setDeviceHash("device-hash-1");
        active.setIssuedAt(Instant.now().minusSeconds(60));
        active.setExpiresAt(Instant.now().plusSeconds(600));
        active.setScopes(Set.of("openid"));

        AuthSession expired = new AuthSession();
        expired.setId("01HAR3VQKT3W2X9B6AJ2N4PZ1Z");
        expired.setUserId("user-1");
        expired.setDeviceHash("device-hash-2");
        expired.setIssuedAt(Instant.now().minusSeconds(3600));
        expired.setExpiresAt(Instant.now().minusSeconds(60));

        when(sessionRepository.findByUserIdAndRevokedFalseOrderByIssuedAtDesc("user-1"))
                .thenReturn(List.of(active, expired));

        SessionCollection collection = authQueryService.currentSessions("user-1");

        assertThat(collection.sessions()).hasSize(1);
        assertThat(collection.sessions().getFirst().sessionId()).isEqualTo("01HAR3VQKT3W2X9B6AJ2N4PZ1Q");
        assertThat(collection.nextCursor()).isNull();
    }

    @Test
    void shouldReturnInactiveWhenTokenBlacklisted() {
        when(tokenSafetyService.isAccessTokenBlacklisted(any())).thenReturn(true);

        TokenIntrospectionResponse response = authQueryService.introspect("access-token-value");

        assertThat(response.active()).isFalse();
        assertThat(response.exp()).isNull();
    }

    @Test
    void shouldReturnActiveIntrospectionWhenTokenValid() {
        Instant issuedAt = Instant.now().minusSeconds(30);
        Instant expiresAt = Instant.now().plusSeconds(600);
        Jwt jwt = new Jwt(
                "access-token",
                issuedAt,
                expiresAt,
                Map.of("alg", "RS256"),
                Map.of("sub", "user-2", "scope", "openid offline_access"));

        when(tokenSafetyService.isAccessTokenBlacklisted(any())).thenReturn(false);
        when(jwtDecoder.decode("access-token")).thenReturn(jwt);
        when(sessionRepository.existsByUserIdAndRevokedFalse("user-2")).thenReturn(true);

        TokenIntrospectionResponse response = authQueryService.introspect("access-token");

        assertThat(response.active()).isTrue();
        assertThat(response.sub()).isEqualTo("user-2");
        assertThat(response.scope()).isEqualTo("openid offline_access");
        assertThat(response.exp()).isEqualTo(expiresAt.getEpochSecond());
    }

    @Test
    void shouldReturnInactiveWhenSessionNotActive() {
        Instant issuedAt = Instant.now().minusSeconds(30);
        Instant expiresAt = Instant.now().plusSeconds(120);
        Jwt jwt = new Jwt(
                "access-token",
                issuedAt,
                expiresAt,
                Map.of("alg", "RS256"),
                Map.of("sub", "user-3", "scope", "openid"));

        when(tokenSafetyService.isAccessTokenBlacklisted(any())).thenReturn(false);
        when(jwtDecoder.decode(eq("access-token"))).thenReturn(jwt);
        when(sessionRepository.existsByUserIdAndRevokedFalse("user-3")).thenReturn(false);

        TokenIntrospectionResponse response = authQueryService.introspect("access-token");

        assertThat(response.active()).isFalse();
        assertThat(response.sub()).isNull();
    }
}
