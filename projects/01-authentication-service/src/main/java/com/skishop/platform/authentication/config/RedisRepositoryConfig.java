package com.skishop.platform.authentication.config;

import com.skishop.platform.authentication.redis.repository.TokenBlacklistRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.RedisKeyValueAdapter.EnableKeyspaceEvents;
import org.springframework.data.redis.repository.configuration.EnableRedisRepositories;

@Configuration
@ConditionalOnProperty(name = "auth.blacklist.redis.enabled", havingValue = "true", matchIfMissing = true)
@EnableRedisRepositories(basePackageClasses = TokenBlacklistRepository.class, enableKeyspaceEvents = EnableKeyspaceEvents.ON_STARTUP)
public class RedisRepositoryConfig {
}
