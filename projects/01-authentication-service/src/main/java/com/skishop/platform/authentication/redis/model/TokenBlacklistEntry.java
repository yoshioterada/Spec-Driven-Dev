package com.skishop.platform.authentication.redis.model;

import java.time.Duration;
import java.util.Objects;
import org.springframework.data.annotation.Id;
import org.springframework.data.redis.core.RedisHash;
import org.springframework.data.redis.core.TimeToLive;

@RedisHash("token:blacklist")
public class TokenBlacklistEntry {

    public enum TokenType {
        REFRESH("token:blacklist:refresh:"),
        ACCESS("token:blacklist:access:");

        private final String keyPrefix;

        TokenType(String keyPrefix) {
            this.keyPrefix = keyPrefix;
        }

        public String keyPrefix() {
            return keyPrefix;
        }
    }

    @Id
    private String id;

    private TokenType tokenType;

    private String tokenHash;

    @TimeToLive
    private Duration timeToLive;

    protected TokenBlacklistEntry() {
        // For mapping frameworks
    }

    private TokenBlacklistEntry(String id, TokenType tokenType, String tokenHash, Duration timeToLive) {
        this.id = id;
        this.tokenType = Objects.requireNonNull(tokenType, "tokenType must not be null");
        this.tokenHash = Objects.requireNonNull(tokenHash, "tokenHash must not be null");
        this.timeToLive = Objects.requireNonNull(timeToLive, "timeToLive must not be null");
    }

    public static TokenBlacklistEntry refresh(String tokenHash, Duration ttl) {
        return new TokenBlacklistEntry(key(TokenType.REFRESH, tokenHash), TokenType.REFRESH, tokenHash, ttl);
    }

    public static TokenBlacklistEntry access(String tokenHash, Duration ttl) {
        return new TokenBlacklistEntry(key(TokenType.ACCESS, tokenHash), TokenType.ACCESS, tokenHash, ttl);
    }

    public static String key(TokenType type, String tokenHash) {
        return type.keyPrefix() + tokenHash;
    }

    public String getId() {
        return id;
    }

    public TokenType getTokenType() {
        return tokenType;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public Duration getTimeToLive() {
        return timeToLive;
    }

    public void setTimeToLive(Duration timeToLive) {
        this.timeToLive = Objects.requireNonNull(timeToLive, "timeToLive must not be null");
    }

}
