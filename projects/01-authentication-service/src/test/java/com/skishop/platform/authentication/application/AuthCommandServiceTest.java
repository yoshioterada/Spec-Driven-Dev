package com.skishop.platform.authentication.application;

import com.skishop.platform.authentication.config.SessionProperties;
import com.skishop.platform.authentication.config.TokenProperties;
import com.skishop.platform.authentication.domain.model.AuthSession;
import com.skishop.platform.authentication.domain.model.RefreshToken;
import com.skishop.platform.authentication.domain.repository.RefreshTokenRepository;
import com.skishop.platform.authentication.domain.repository.SessionRepository;
import com.skishop.platform.authentication.dto.AuthSessionRequest;
import com.skishop.platform.authentication.dto.TokenResponse;
import com.skishop.platform.authentication.oauth.AuthorizationCodeExchangeClient;
import com.skishop.platform.authentication.oauth.OAuthTokenResult;
import com.skishop.platform.authentication.support.OAuthProviderException;
import com.skishop.platform.authentication.support.RedisTokenSafetyService;
import com.skishop.platform.authentication.support.TokenHash;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthCommandServiceTest {

    private static final String VALID_VERIFIER = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~";

    private final AuthorizationCodeExchangeClient authorizationCodeExchangeClient = mock(AuthorizationCodeExchangeClient.class);
    private final SessionRepository sessionRepository = mock(SessionRepository.class);
    private final RefreshTokenRepository refreshTokenRepository = mock(RefreshTokenRepository.class);
    private final RedisTokenSafetyService tokenSafetyService = mock(RedisTokenSafetyService.class);
    private final OutboxService outboxService = mock(OutboxService.class);
    private final JwtDecoder jwtDecoder = mock(JwtDecoder.class);
        private final ObservationRegistry observationRegistry = ObservationRegistry.create();
        private final MeterRegistry meterRegistry = new SimpleMeterRegistry();

    private AuthCommandService service;

    @BeforeEach
    void setUp() {
        TokenProperties tokenProperties = new TokenProperties(10, 14);
        SessionProperties sessionProperties = new SessionProperties(3);
        TokenHash tokenHash = new TokenHash();

        service = new AuthCommandService(authorizationCodeExchangeClient, sessionRepository,
                refreshTokenRepository, tokenProperties, sessionProperties, tokenHash, tokenSafetyService,
                outboxService, jwtDecoder, observationRegistry, meterRegistry);
    }

    @Test
    void shouldPersistSessionAndReturnTokenResponse() {
        OAuthTokenResult oauthTokenResult = new OAuthTokenResult("access-token", "refresh-token", 3600L,
                "Bearer", "openid profile", "id-token", 7200L);
        when(authorizationCodeExchangeClient.exchangeAuthorizationCode(any(), any(), any()))
                .thenReturn(oauthTokenResult);

        Instant now = Instant.parse("2024-10-05T10:15:30Z");
        Jwt jwt = Jwt.withTokenValue("id-token")
                .headers(headers -> headers.put("alg", "RS256"))
                .claims(claims -> claims.putAll(Map.of("sub", "user-123")))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(3600))
                .build();
        when(jwtDecoder.decode("id-token")).thenReturn(jwt);
        when(sessionRepository.findByUserIdAndRevokedFalseOrderByIssuedAtDesc("user-123"))
                .thenReturn(List.of());
        when(sessionRepository.save(any(AuthSession.class))).thenAnswer(invocation -> invocation.getArgument(0));

        TokenResponse response = service.createSession(
                new AuthSessionRequest("code", VALID_VERIFIER, "https://app/callback"),
                "idempotency-key", "fingerprint");

        assertThat(response.accessToken()).isEqualTo("access-token");
        assertThat(response.refreshToken()).isEqualTo("refresh-token");
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.scope()).isEqualTo("openid profile");

        ArgumentCaptor<AuthSession> sessionCaptor = ArgumentCaptor.forClass(AuthSession.class);
        verify(sessionRepository).save(sessionCaptor.capture());
        AuthSession persisted = sessionCaptor.getValue();
        assertThat(persisted.getUserId()).isEqualTo("user-123");
        assertThat(persisted.getRefreshTokens()).hasSize(1);
        verify(outboxService).enqueueSessionEstablished(persisted);

        Timer latencyTimer = meterRegistry.find("auth.session.create.latency").timer();
        assertThat(latencyTimer).isNotNull();
        assertThat(latencyTimer.count()).isEqualTo(1);
    }

    @Test
    void shouldRejectInvalidPkceVerifier() {
        assertThatThrownBy(() -> service.createSession(
                new AuthSessionRequest("code", "invalid verifier", "https://app/callback"), null, null))
                .isInstanceOf(OAuthProviderException.class)
                .extracting(ex -> ((OAuthProviderException) ex).errorType().errorCode())
                .isEqualTo("identity.auth.invalid_request");
    }

        @Test
        void shouldPropagateAdminOverrideReasonWhenRevokingSession() {
                AuthSession session = activeSession("01HAR3VQKT3W2X9B6AJ2N4PZ1Q", "user-123", "refresh-hash-1");
                when(sessionRepository.findById(session.getId())).thenReturn(Optional.of(session));
                when(sessionRepository.save(any(AuthSession.class))).thenAnswer(invocation -> invocation.getArgument(0));

                service.revokeSession(session.getId(), "admin-operator", true);

                ArgumentCaptor<AuthSession> savedSessionCaptor = ArgumentCaptor.forClass(AuthSession.class);
                ArgumentCaptor<AuthSession> eventSessionCaptor = ArgumentCaptor.forClass(AuthSession.class);
                ArgumentCaptor<String> reasonCaptor = ArgumentCaptor.forClass(String.class);

                verify(sessionRepository).save(savedSessionCaptor.capture());
                AuthSession saved = savedSessionCaptor.getValue();
                assertThat(saved.isRevoked()).isTrue();
                assertThat(saved.getRevokeReason()).isEqualTo("ADMIN_OVERRIDE");

                verify(outboxService).enqueueSessionRevoked(eventSessionCaptor.capture(), reasonCaptor.capture());
                assertThat(reasonCaptor.getValue()).isEqualTo("ADMIN_OVERRIDE");
                assertThat(eventSessionCaptor.getValue().getRevokeReason()).isEqualTo("ADMIN_OVERRIDE");

                verify(tokenSafetyService).blacklistRefreshToken("refresh-hash-1");
        }

        @Test
        void shouldPropagateUserRequestReasonWhenSelfRevoking() {
                AuthSession session = activeSession("01HAR3VQKT3W2X9B6AJ2N4PZ1R", "user-987", "refresh-hash-2");
                when(sessionRepository.findById(session.getId())).thenReturn(Optional.of(session));
                when(sessionRepository.save(any(AuthSession.class))).thenAnswer(invocation -> invocation.getArgument(0));

                service.revokeSession(session.getId(), "user-987", false);

                ArgumentCaptor<AuthSession> savedSessionCaptor = ArgumentCaptor.forClass(AuthSession.class);
                ArgumentCaptor<AuthSession> eventSessionCaptor = ArgumentCaptor.forClass(AuthSession.class);
                ArgumentCaptor<String> reasonCaptor = ArgumentCaptor.forClass(String.class);

                verify(sessionRepository).save(savedSessionCaptor.capture());
                AuthSession saved = savedSessionCaptor.getValue();
                assertThat(saved.isRevoked()).isTrue();
                assertThat(saved.getRevokeReason()).isEqualTo("USER_REQUEST");

                verify(outboxService).enqueueSessionRevoked(eventSessionCaptor.capture(), reasonCaptor.capture());
                assertThat(reasonCaptor.getValue()).isEqualTo("USER_REQUEST");
                assertThat(eventSessionCaptor.getValue().getRevokeReason()).isEqualTo("USER_REQUEST");

                verify(tokenSafetyService).blacklistRefreshToken("refresh-hash-2");
        }

        private AuthSession activeSession(String sessionId, String userId, String refreshHash) {
                Instant issuedAt = Instant.parse("2024-10-05T10:15:30Z");
                AuthSession session = new AuthSession();
                session.setId(sessionId);
                session.setUserId(userId);
                session.setDeviceHash("device-hash");
                session.setIssuedAt(issuedAt);
                session.setExpiresAt(issuedAt.plusSeconds(7200));

                RefreshToken refreshToken = new RefreshToken();
                refreshToken.setJwtId(refreshHash);
                refreshToken.setExpiresAt(issuedAt.plusSeconds(14400));
                session.addRefreshToken(refreshToken);
                return session;
        }
}
