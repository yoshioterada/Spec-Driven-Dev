package com.skishop.platform.authentication.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.skishop.platform.authentication.config.BlacklistProperties;
import com.skishop.platform.authentication.redis.model.TokenBlacklistEntry;
import com.skishop.platform.authentication.redis.repository.TokenBlacklistRepository;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class RedisTokenSafetyServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private TokenBlacklistRepository blacklistRepository;

    private BlacklistProperties properties;

    private RedisTokenSafetyService service;

    @BeforeEach
    void setUp() {
        properties = new BlacklistProperties();
        properties.setAccessTokenTtl(Duration.ofMinutes(5));
        properties.setRefreshTokenTtl(Duration.ofDays(7));
        properties.setLockTtl(Duration.ofSeconds(12));

        service = new RedisTokenSafetyService(redisTemplate, properties, blacklistRepository);

        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void tryAcquireRefreshLockDelegatesToRedisWithConfiguredTtl() {
        when(valueOperations.setIfAbsent(eq("token:lock:refresh:tokenHash"), eq("1"), eq(properties.getLockTtl())))
                .thenReturn(Boolean.TRUE);

        boolean acquired = service.tryAcquireRefreshLock("tokenHash");

        assertTrue(acquired);
        verify(valueOperations).setIfAbsent(eq("token:lock:refresh:tokenHash"), eq("1"), eq(properties.getLockTtl()));
    }

    @Test
    void releaseRefreshLockRemovesRedisKey() {
        service.releaseRefreshLock("tokenHash");

        verify(redisTemplate).delete("token:lock:refresh:tokenHash");
    }

    @Test
    void blacklistRefreshTokenPersistsEntryWithRefreshTtl() {
        when(blacklistRepository.save(any(TokenBlacklistEntry.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.blacklistRefreshToken("refreshHash");

        ArgumentCaptor<TokenBlacklistEntry> captor = ArgumentCaptor.forClass(TokenBlacklistEntry.class);
        verify(blacklistRepository).save(captor.capture());

        TokenBlacklistEntry saved = captor.getValue();
        assertThat(saved.getTokenType()).isEqualTo(TokenBlacklistEntry.TokenType.REFRESH);
        assertThat(saved.getTokenHash()).isEqualTo("refreshHash");
        assertThat(saved.getTimeToLive()).isEqualTo(properties.getRefreshTokenTtl());
    }

    @Test
    void blacklistAccessTokenPersistsEntryWithAccessTtl() {
        when(blacklistRepository.save(any(TokenBlacklistEntry.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.blacklistAccessToken("accessHash");

        ArgumentCaptor<TokenBlacklistEntry> captor = ArgumentCaptor.forClass(TokenBlacklistEntry.class);
        verify(blacklistRepository).save(captor.capture());

        TokenBlacklistEntry saved = captor.getValue();
        assertThat(saved.getTokenType()).isEqualTo(TokenBlacklistEntry.TokenType.ACCESS);
        assertThat(saved.getTokenHash()).isEqualTo("accessHash");
        assertThat(saved.getTimeToLive()).isEqualTo(properties.getAccessTokenTtl());
    }

    @Test
    void isRefreshTokenBlacklistedReturnsRepositoryResult() {
        String key = TokenBlacklistEntry.key(TokenBlacklistEntry.TokenType.REFRESH, "hash");
        when(blacklistRepository.existsById(key)).thenReturn(true);

        assertTrue(service.isRefreshTokenBlacklisted("hash"));
        verify(blacklistRepository).existsById(key);
    }

    @Test
    void isAccessTokenBlacklistedReturnsFalseWhenRepositoryThrows() {
        String key = TokenBlacklistEntry.key(TokenBlacklistEntry.TokenType.ACCESS, "hash");
        when(blacklistRepository.existsById(key)).thenThrow(new RuntimeException("Redis unavailable"));

        assertFalse(service.isAccessTokenBlacklisted("hash"));
        verify(blacklistRepository).existsById(key);
    }
}
