package com.skishop.platform.authentication.application;

import com.skishop.platform.authentication.domain.model.AuthSession;
import com.skishop.platform.authentication.domain.repository.SessionRepository;
import com.skishop.platform.authentication.dto.SessionCollection;
import com.skishop.platform.authentication.dto.SessionSummary;
import com.skishop.platform.authentication.dto.TokenIntrospectionResponse;
import com.skishop.platform.authentication.support.RedisTokenSafetyService;
import com.skishop.platform.authentication.support.TokenHash;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
@Transactional(readOnly = true)
public class AuthQueryService {

    private static final Logger log = LoggerFactory.getLogger(AuthQueryService.class);

    private final SessionRepository sessionRepository;
    private final RedisTokenSafetyService tokenSafetyService;
    private final TokenHash tokenHash;
    private final JwtDecoder jwtDecoder;

    public AuthQueryService(SessionRepository sessionRepository,
            RedisTokenSafetyService tokenSafetyService,
            TokenHash tokenHash,
            JwtDecoder jwtDecoder) {
        this.sessionRepository = Objects.requireNonNull(sessionRepository, "sessionRepository must not be null");
        this.tokenSafetyService = Objects.requireNonNull(tokenSafetyService, "tokenSafetyService must not be null");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash must not be null");
        this.jwtDecoder = Objects.requireNonNull(jwtDecoder, "jwtDecoder must not be null");
    }

    public SessionCollection currentSessions(String userId) {
        String normalizedUserId = StringUtils.hasText(userId) ? userId.trim() : null;
        if (!StringUtils.hasText(normalizedUserId)) {
            throw new IllegalArgumentException("userId must not be blank");
        }

        Instant now = Instant.now();
        List<SessionSummary> sessions = sessionRepository.findByUserIdAndRevokedFalseOrderByIssuedAtDesc(normalizedUserId)
                .stream()
                .filter(session -> session.getExpiresAt() == null || session.getExpiresAt().isAfter(now))
                .map(this::toSummary)
                .toList();
        return new SessionCollection(sessions, null);
    }

    public TokenIntrospectionResponse introspect(String token) {
        if (!StringUtils.hasText(token)) {
            log.debug("Token introspection requested with blank token");
            return inactive();
        }

        String tokenHashValue;
        try {
            tokenHashValue = tokenHash.hash(token);
        } catch (IllegalArgumentException ex) {
            log.debug("Failed to hash token for introspection: {}", ex.getMessage());
            return inactive();
        }

        if (tokenSafetyService.isAccessTokenBlacklisted(tokenHashValue)) {
            log.info("Access token is blacklisted");
            return inactive();
        }

        Jwt jwt;
        try {
            jwt = jwtDecoder.decode(token);
        } catch (JwtException ex) {
            log.debug("Failed to decode access token: {}", ex.getMessage());
            return inactive();
        }

        Instant expiresAt = jwt.getExpiresAt();
        if (expiresAt == null) {
            log.debug("Decoded token missing expiresAt claim");
            return inactive();
        }

        Instant now = Instant.now();
        if (now.isAfter(expiresAt)) {
            log.debug("Token expired at {}", expiresAt);
            return inactiveWithExpiration(expiresAt);
        }

        String subject = jwt.getSubject();
        if (!StringUtils.hasText(subject) || !sessionRepository.existsByUserIdAndRevokedFalse(subject)) {
            log.debug("Token subject does not map to an active session");
            return inactive();
        }

        String scope = resolveScope(jwt);
        Long exp = expiresAt.getEpochSecond();
        return new TokenIntrospectionResponse(true, scope, subject, exp);
    }

    private SessionSummary toSummary(AuthSession session) {
        return new SessionSummary(session.getId(), session.getDeviceHash(), session.getIssuedAt(), session.getExpiresAt());
    }

    private TokenIntrospectionResponse inactive() {
        return new TokenIntrospectionResponse(false, null, null, null);
    }

    private TokenIntrospectionResponse inactiveWithExpiration(Instant expiresAt) {
        Long exp = expiresAt != null ? expiresAt.getEpochSecond() : null;
        return new TokenIntrospectionResponse(false, null, null, exp);
    }

    private String resolveScope(Jwt jwt) {
        Object scopeClaim = jwt.getClaims().get("scope");
        if (scopeClaim == null) {
            scopeClaim = jwt.getClaims().get("scp");
        }
        if (scopeClaim instanceof String scopeString) {
            return scopeString;
        }
        if (scopeClaim instanceof Collection<?> scopes) {
            return scopes.stream()
                    .map(Object::toString)
                    .collect(Collectors.joining(" "));
        }
        return null;
    }
}
