package com.skishop.platform.authentication;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.skishop.platform.authentication.oauth.AuthorizationCodeExchangeClient;
import com.skishop.platform.authentication.testing.PostgresTestContainer;
import com.skishop.platform.authentication.redis.repository.TokenBlacklistRepository;

@SpringBootTest(properties = {
    "auth.security.jwt.mock-mode=true",
    "auth.blacklist.redis.enabled=false",
    "spring.main.allow-bean-definition-overriding=true"
})
@Import(AuthenticationServiceApplicationTests.MockBeanConfig.class)
class AuthenticationServiceApplicationTests extends PostgresTestContainer {

    @Test
    void contextLoads() {
        // Ensures the Spring context can start with baseline configuration.
    }

    @DynamicPropertySource
    static void disableRedisRepositories(DynamicPropertyRegistry registry) {
        registry.add("auth.blacklist.redis.enabled", () -> false);
    }

    @TestConfiguration
    static class MockBeanConfig {

        @Bean
        @Primary
        AuthorizationCodeExchangeClient mockAuthorizationCodeExchangeClient() {
            return org.mockito.Mockito.mock(AuthorizationCodeExchangeClient.class);
        }

        @Bean
        @Primary
        TokenBlacklistRepository tokenBlacklistRepository() {
            return org.mockito.Mockito.mock(TokenBlacklistRepository.class);
        }

        @Bean
        @Primary
        StringRedisTemplate stringRedisTemplate() {
            return org.mockito.Mockito.mock(StringRedisTemplate.class);
        }
    }
}
