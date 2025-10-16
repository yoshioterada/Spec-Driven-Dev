package com.skishop.platform.authentication.support;

import com.skishop.platform.authentication.config.BlacklistProperties;
import com.skishop.platform.authentication.redis.model.TokenBlacklistEntry;
import com.skishop.platform.authentication.redis.repository.TokenBlacklistRepository;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
public class RedisTokenSafetyService {

    private static final Logger log = LoggerFactory.getLogger(RedisTokenSafetyService.class);

    private static final String REFRESH_LOCK_PREFIX = "token:lock:refresh:";

    private final StringRedisTemplate redisTemplate;
    private final BlacklistProperties properties;
    private final TokenBlacklistRepository blacklistRepository;

    public RedisTokenSafetyService(StringRedisTemplate redisTemplate, BlacklistProperties properties,
            TokenBlacklistRepository blacklistRepository) {
        this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
        this.properties = Objects.requireNonNull(properties, "properties must not be null");
        this.blacklistRepository = Objects.requireNonNull(blacklistRepository, "blacklistRepository must not be null");
    }

    public boolean tryAcquireRefreshLock(String tokenHash) {
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                REFRESH_LOCK_PREFIX + tokenHash,
                "1",
                properties.getLockTtl());
        return Boolean.TRUE.equals(acquired);
    }

    public void releaseRefreshLock(String tokenHash) {
        redisTemplate.delete(REFRESH_LOCK_PREFIX + tokenHash);
    }

    public void blacklistRefreshToken(String tokenHash) {
        persistBlacklistEntry(TokenBlacklistEntry.refresh(tokenHash, properties.getRefreshTokenTtl()));
    }

    public boolean isRefreshTokenBlacklisted(String tokenHash) {
        return existsById(TokenBlacklistEntry.key(TokenBlacklistEntry.TokenType.REFRESH, tokenHash));
    }

    public void blacklistAccessToken(String tokenHash) {
        persistBlacklistEntry(TokenBlacklistEntry.access(tokenHash, properties.getAccessTokenTtl()));
    }

    public boolean isAccessTokenBlacklisted(String tokenHash) {
        return existsById(TokenBlacklistEntry.key(TokenBlacklistEntry.TokenType.ACCESS, tokenHash));
    }

    private void persistBlacklistEntry(TokenBlacklistEntry entry) {
        try {
            blacklistRepository.save(entry);
        } catch (Exception ex) {
            log.warn("Failed to persist blacklist entry for token {}: {}", entry.getTokenHash(), ex.getMessage());
        }
    }

    private boolean existsById(String key) {
        try {
            return blacklistRepository.existsById(key);
        } catch (Exception ex) {
            log.warn("Failed to check blacklist entry {}: {}", key, ex.getMessage());
            return false;
        }
    }
}
