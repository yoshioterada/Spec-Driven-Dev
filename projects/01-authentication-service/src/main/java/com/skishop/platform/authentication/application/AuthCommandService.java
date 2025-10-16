package com.skishop.platform.authentication.application;

import com.skishop.platform.authentication.config.SessionProperties;
import com.skishop.platform.authentication.config.TokenProperties;
import com.skishop.platform.authentication.domain.model.AuthSession;
import com.skishop.platform.authentication.domain.model.RefreshToken;
import com.skishop.platform.authentication.domain.repository.RefreshTokenRepository;
import com.skishop.platform.authentication.domain.repository.SessionRepository;
import com.skishop.platform.authentication.dto.AuthSessionRequest;
import com.skishop.platform.authentication.dto.RefreshSessionRequest;
import com.skishop.platform.authentication.dto.TokenResponse;
import com.skishop.platform.authentication.oauth.AuthorizationCodeExchangeClient;
import com.skishop.platform.authentication.oauth.OAuthTokenResult;
import com.skishop.platform.authentication.support.OAuthProviderException;
import com.skishop.platform.authentication.support.OAuthProviderException.OAuthErrorType;
import com.skishop.platform.authentication.support.RedisTokenSafetyService;
import com.skishop.platform.authentication.support.TokenHash;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import io.micrometer.common.KeyValue;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class AuthCommandService {

    private static final Logger log = LoggerFactory.getLogger(AuthCommandService.class);
    private static final String SESSION_CAP_REASON = "SESSION_CAP_EXCEEDED";
    private static final String USER_REQUEST_REASON = "USER_REQUEST";
    private static final String ADMIN_OVERRIDE_REASON = "ADMIN_OVERRIDE";

    private final AuthorizationCodeExchangeClient authorizationCodeExchangeClient;
    private final SessionRepository sessionRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final TokenProperties tokenProperties;
    private final SessionProperties sessionProperties;
    private final TokenHash tokenHash;
    private final RedisTokenSafetyService tokenSafetyService;
    private final OutboxService outboxService;
    private final JwtDecoder jwtDecoder;
    private final ObservationRegistry observationRegistry;
    private final MeterRegistry meterRegistry;

    public AuthCommandService(AuthorizationCodeExchangeClient authorizationCodeExchangeClient,
            SessionRepository sessionRepository,
            RefreshTokenRepository refreshTokenRepository,
            TokenProperties tokenProperties,
            SessionProperties sessionProperties,
            TokenHash tokenHash,
            RedisTokenSafetyService tokenSafetyService,
            OutboxService outboxService,
            JwtDecoder jwtDecoder,
            ObservationRegistry observationRegistry,
            MeterRegistry meterRegistry) {
        this.authorizationCodeExchangeClient = Objects.requireNonNull(authorizationCodeExchangeClient,
                "authorizationCodeExchangeClient must not be null");
        this.sessionRepository = Objects.requireNonNull(sessionRepository, "sessionRepository must not be null");
        this.refreshTokenRepository = Objects.requireNonNull(refreshTokenRepository,
                "refreshTokenRepository must not be null");
        this.tokenProperties = Objects.requireNonNull(tokenProperties, "tokenProperties must not be null");
        this.sessionProperties = Objects.requireNonNull(sessionProperties, "sessionProperties must not be null");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash must not be null");
        this.tokenSafetyService = Objects.requireNonNull(tokenSafetyService,
                "tokenSafetyService must not be null");
        this.outboxService = Objects.requireNonNull(outboxService, "outboxService must not be null");
        this.jwtDecoder = Objects.requireNonNull(jwtDecoder, "jwtDecoder must not be null");
        this.observationRegistry = Objects.requireNonNull(observationRegistry,
                "observationRegistry must not be null");
        this.meterRegistry = Objects.requireNonNull(meterRegistry, "meterRegistry must not be null");
    }

    @Transactional
    public TokenResponse createSession(AuthSessionRequest request, String idempotencyKey, String deviceFingerprint) {
    Observation observation = Observation.start("auth.session.create", observationRegistry)
        .contextualName("auth session create");
    Timer.Sample sample = Timer.start(meterRegistry);
    String outcome = "success";
        validatePkceVerifier(request.codeVerifier());
        log.debug("Executing PKCE exchange for redirectUri={} idempotencyKeyPresent={}",
                request.redirectUri(), StringUtils.hasText(idempotencyKey));

        try (Observation.Scope ignored = observation.openScope()) {
            OAuthTokenResult result = authorizationCodeExchangeClient.exchangeAuthorizationCode(
                    request.code(), request.codeVerifier(), request.redirectUri());

            if (!StringUtils.hasText(result.refreshToken())) {
                throw new OAuthProviderException(OAuthErrorType.PROVIDER_ERROR,
                        "OAuth provider did not return a refresh token", null, null);
            }

            Jwt idToken = decodeIdToken(result.idToken());
            String userId = idToken.getSubject();
            if (!StringUtils.hasText(userId)) {
                throw new OAuthProviderException(OAuthErrorType.INVALID_REQUEST,
                        "ID token is missing subject claim", null, null);
            }

            observation.highCardinalityKeyValue(KeyValue.of("user.hash", hashIdentifier(userId)));

            Instant now = Instant.now();
            enforceSessionCap(userId, now);

            AuthSession session = new AuthSession();
            session.setUserId(userId);
            session.setDeviceHash(resolveDeviceHash(deviceFingerprint, userId, result.refreshToken()));
            session.setScopes(parseScopes(result.scope()));
            session.setIssuedAt(now);
            session.setExpiresAt(now.plus(tokenProperties.accessTtlMinutes(), ChronoUnit.MINUTES));

            RefreshToken refreshToken = new RefreshToken();
            String refreshHash = tokenHash.hash(result.refreshToken());
            refreshToken.setJwtId(refreshHash);
            refreshToken.setExpiresAt(now.plus(tokenProperties.refreshTtlDays(), ChronoUnit.DAYS));
            session.addRefreshToken(refreshToken);

            AuthSession persisted = sessionRepository.save(session);
            outboxService.enqueueSessionEstablished(persisted);

            return new TokenResponse(
                    result.accessToken(),
                    result.refreshToken(),
                    result.tokenType(),
                    result.expiresIn(),
                    result.scope(),
                    result.idToken(),
                    now);
        } catch (OAuthProviderException ex) {
            outcome = mapOutcome(ex);
            observation.error(ex);
            throw ex;
        } catch (RuntimeException ex) {
            outcome = "unexpected";
            observation.error(ex);
            throw ex;
        } finally {
            observation.lowCardinalityKeyValue(KeyValue.of("result", outcome));
            observation.stop();
            sample.stop(meterRegistry.timer("auth.session.create.latency", "result", outcome));
        }
    }

    @Transactional
    public TokenResponse refreshSession(RefreshSessionRequest request) {
        Observation observation = Observation.start("auth.session.refresh", observationRegistry)
                .contextualName("auth session refresh");
        Timer.Sample sample = Timer.start(meterRegistry);
        String outcome = "success";
        if (!StringUtils.hasText(request.refreshToken())) {
            throw new OAuthProviderException(OAuthErrorType.INVALID_REQUEST,
                    "Refresh token must be provided", null, null);
        }

        String tokenHashValue = tokenHash.hash(request.refreshToken());
        if (!tokenSafetyService.tryAcquireRefreshLock(tokenHashValue)) {
            throw new OAuthProviderException(OAuthErrorType.INVALID_GRANT,
                    "Refresh token is already being processed", null, null);
        }

        try (Observation.Scope ignored = observation.openScope()) {
            if (tokenSafetyService.isRefreshTokenBlacklisted(tokenHashValue)) {
                throw new OAuthProviderException(OAuthErrorType.INVALID_GRANT,
                        "Refresh token has been revoked", null, null);
            }

            RefreshToken refreshToken = refreshTokenRepository.findByJwtId(tokenHashValue)
                    .orElseThrow(() -> new OAuthProviderException(OAuthErrorType.INVALID_GRANT,
                            "Unknown refresh token", null, null));

            if (refreshToken.isUsed()) {
                throw new OAuthProviderException(OAuthErrorType.INVALID_GRANT,
                        "Refresh token has already been used", null, null);
            }

            Instant now = Instant.now();
            if (refreshToken.getExpiresAt().isBefore(now)) {
                throw new OAuthProviderException(OAuthErrorType.INVALID_GRANT,
                        "Refresh token has expired", null, null);
            }

            AuthSession session = refreshToken.getSession();
            if (session.isRevoked() || session.getExpiresAt().isBefore(now)) {
                throw new OAuthProviderException(OAuthErrorType.INVALID_GRANT,
                        "Session is no longer active", null, null);
            }

            OAuthTokenResult refreshed = authorizationCodeExchangeClient.refreshToken(request.refreshToken());

            refreshToken.markUsed(now);
            tokenSafetyService.blacklistRefreshToken(tokenHashValue);

            session.setExpiresAt(now.plus(tokenProperties.accessTtlMinutes(), ChronoUnit.MINUTES));

            if (!StringUtils.hasText(refreshed.refreshToken())) {
                throw new OAuthProviderException(OAuthErrorType.PROVIDER_ERROR,
                        "OAuth provider did not return a replacement refresh token", null, null);
            }

            String newRefreshTokenValue = refreshed.refreshToken();

            String newRefreshHash = tokenHash.hash(newRefreshTokenValue);
            RefreshToken newRefreshToken = new RefreshToken();
            newRefreshToken.setJwtId(newRefreshHash);
            newRefreshToken.setExpiresAt(now.plus(tokenProperties.refreshTtlDays(), ChronoUnit.DAYS));
            session.addRefreshToken(newRefreshToken);

            AuthSession persisted = sessionRepository.save(session);
            outboxService.enqueueSessionEstablished(persisted);

            observation.highCardinalityKeyValue(KeyValue.of("user.hash", hashIdentifier(session.getUserId())));

            return new TokenResponse(
                    refreshed.accessToken(),
                    newRefreshTokenValue,
                    refreshed.tokenType(),
                    refreshed.expiresIn(),
                    refreshed.scope(),
                    refreshed.idToken(),
                    now);
        } catch (OAuthProviderException ex) {
            outcome = mapOutcome(ex);
            observation.error(ex);
            throw ex;
        } catch (RuntimeException ex) {
            outcome = "unexpected";
            observation.error(ex);
            throw ex;
        } finally {
            tokenSafetyService.releaseRefreshLock(tokenHashValue);
            observation.lowCardinalityKeyValue(KeyValue.of("result", outcome));
            observation.stop();
            sample.stop(meterRegistry.timer("auth.session.refresh.latency", "result", outcome));
        }
    }

    @Transactional
    public void revokeSession(String sessionId, String requesterUserId, boolean adminOverride) {
    Observation observation = Observation.start("auth.session.revoke", observationRegistry)
        .contextualName("auth session revoke");
    Timer.Sample sample = Timer.start(meterRegistry);
    String outcome = "success";
    String reason = adminOverride ? ADMIN_OVERRIDE_REASON : USER_REQUEST_REASON;
        AuthSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> new OAuthProviderException(OAuthErrorType.INVALID_REQUEST,
                        "Session not found", null, null));

        if (session.isRevoked()) {
            return;
        }

        if (!adminOverride && !Objects.equals(session.getUserId(), requesterUserId)) {
            throw new OAuthProviderException(OAuthErrorType.INVALID_REQUEST,
                    "Session does not belong to requester", null, null);
        }

        Instant now = Instant.now();
        try (Observation.Scope ignored = observation.openScope()) {
            observation.highCardinalityKeyValue(KeyValue.of("user.hash", hashIdentifier(session.getUserId())));
            session.revoke(reason, now);
            session.getRefreshTokens().forEach(refreshToken -> {
                if (!refreshToken.isUsed()) {
                    refreshToken.markUsed(now);
                }
                tokenSafetyService.blacklistRefreshToken(refreshToken.getJwtId());
            });

            AuthSession persisted = sessionRepository.save(session);
            outboxService.enqueueSessionRevoked(persisted, reason);
        } catch (OAuthProviderException ex) {
            outcome = mapOutcome(ex);
            reason = outcome;
            observation.error(ex);
            throw ex;
        } catch (RuntimeException ex) {
            outcome = "unexpected";
            reason = "unexpected";
            observation.error(ex);
            throw ex;
        } finally {
            observation.lowCardinalityKeyValue(KeyValue.of("result", outcome));
            observation.stop();
            sample.stop(meterRegistry.timer("auth.session.revocation.lag", "result", outcome, "reason", reason));
        }
    }

    private void enforceSessionCap(String userId, Instant now) {
        List<AuthSession> activeSessions = new ArrayList<>(
                sessionRepository.findByUserIdAndRevokedFalseOrderByIssuedAtDesc(userId));
        if (activeSessions.size() < sessionProperties.maxActivePerUser()) {
            return;
        }

        AuthSession sessionToRevoke = activeSessions.get(activeSessions.size() - 1);
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            sessionToRevoke.revoke(SESSION_CAP_REASON, now);
            sessionToRevoke.getRefreshTokens().forEach(refreshToken -> {
                if (!refreshToken.isUsed()) {
                    refreshToken.markUsed(now);
                }
                tokenSafetyService.blacklistRefreshToken(refreshToken.getJwtId());
            });
            sessionRepository.save(sessionToRevoke);
            outboxService.enqueueSessionRevoked(sessionToRevoke, SESSION_CAP_REASON);
        } finally {
            sample.stop(meterRegistry.timer("auth.session.revocation.lag", "result", "success", "reason",
                    SESSION_CAP_REASON));
        }
    }

    private Jwt decodeIdToken(String idToken) {
        if (!StringUtils.hasText(idToken)) {
            throw new OAuthProviderException(OAuthErrorType.PROVIDER_ERROR,
                    "OAuth provider did not return an ID token", null, null);
        }
        try {
            return jwtDecoder.decode(idToken);
        } catch (JwtException ex) {
            throw new OAuthProviderException(OAuthErrorType.INVALID_REQUEST,
                    "Unable to decode ID token", null, null);
        }
    }

    private String resolveDeviceHash(String deviceFingerprint, String userId, String refreshTokenValue) {
        String source = StringUtils.hasText(deviceFingerprint)
                ? deviceFingerprint.trim()
                : userId + ':' + refreshTokenValue;
        return tokenHash.hash(source);
    }

    private String hashIdentifier(String raw) {
        return raw == null ? "" : tokenHash.hash(raw);
    }

    private String mapOutcome(OAuthProviderException ex) {
    OAuthErrorType type = ex.errorType();
        return type == null ? "oauth_error" : "oauth_%s".formatted(type.name().toLowerCase());
    }

    private Set<String> parseScopes(String scopeString) {
        if (!StringUtils.hasText(scopeString)) {
            return Set.of();
        }
        return Arrays.stream(scopeString.split(" "))
                .filter(StringUtils::hasText)
                .collect(Collectors.toUnmodifiableSet());
    }

    private void validatePkceVerifier(String codeVerifier) {
        if (codeVerifier == null || codeVerifier.length() < 43 || codeVerifier.length() > 128) {
            throw new OAuthProviderException(OAuthErrorType.INVALID_REQUEST,
                    "codeVerifier must be between 43 and 128 characters per RFC 7636", null, null);
        }
        for (int i = 0; i < codeVerifier.length(); i++) {
            char ch = codeVerifier.charAt(i);
            boolean valid = (ch >= 'A' && ch <= 'Z')
                    || (ch >= 'a' && ch <= 'z')
                    || (ch >= '0' && ch <= '9')
                    || ch == '-' || ch == '.' || ch == '_' || ch == '~';
            if (!valid) {
                throw new OAuthProviderException(OAuthErrorType.INVALID_REQUEST,
                        "codeVerifier contains invalid characters per RFC 7636", null, null);
            }
        }
    }
}
