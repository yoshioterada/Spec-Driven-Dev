package com.skishop.platform.authentication.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.skishop.platform.authentication.domain.model.AuthSession;
import com.skishop.platform.authentication.domain.model.RefreshToken;
import com.skishop.platform.authentication.testing.PostgresTestContainer;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class SessionRepositoryTest extends PostgresTestContainer {

    @Autowired
    private SessionRepository sessionRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Test
    void shouldPersistSessionWithRefreshTokens() {
        AuthSession session = new AuthSession();
        session.setUserId("01HAR3VQKT3W2X9B6AJ2N4PZ1Q");
        session.setDeviceHash("device-hash-1");
        session.setScopes(Set.of("openid", "offline_access"));
        session.setIssuedAt(Instant.now().truncatedTo(ChronoUnit.MILLIS));
        session.setExpiresAt(Instant.now().plus(30, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MILLIS));

        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setJwtId("jwt-id-1");
        refreshToken.setExpiresAt(Instant.now().plus(14, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MILLIS));
        session.addRefreshToken(refreshToken);

        AuthSession saved = sessionRepository.saveAndFlush(session);

        assertThat(saved.getId()).isNotBlank();
        assertThat(saved.getRefreshTokens()).hasSize(1);

        RefreshToken persistedRefreshToken = refreshTokenRepository.findByJwtId("jwt-id-1").orElseThrow();
        assertThat(persistedRefreshToken.getSession().getId()).isEqualTo(saved.getId());
        assertThat(persistedRefreshToken.isUsed()).isFalse();
    }

    @Test
    void shouldEnforceSingleActiveSessionPerDevice() {
        AuthSession sessionOne = new AuthSession();
        sessionOne.setUserId("01HAR3VQKT3W2X9B6AJ2N4PZ1Q");
        sessionOne.setDeviceHash("device-hash-1");
        sessionOne.setScopes(Set.of("openid"));
        sessionOne.setIssuedAt(Instant.now().truncatedTo(ChronoUnit.MILLIS));
        sessionOne.setExpiresAt(Instant.now().plus(15, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MILLIS));
        sessionRepository.saveAndFlush(sessionOne);

        AuthSession sessionTwo = new AuthSession();
        sessionTwo.setUserId("01HAR3VQKT3W2X9B6AJ2N4PZ1Q");
        sessionTwo.setDeviceHash("device-hash-1");
        sessionTwo.setScopes(Set.of("openid"));
        sessionTwo.setIssuedAt(Instant.now().truncatedTo(ChronoUnit.MILLIS));
        sessionTwo.setExpiresAt(Instant.now().plus(20, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MILLIS));

        assertThatThrownBy(() -> {
            sessionRepository.save(sessionTwo);
            sessionRepository.flush();
        }).isInstanceOf(DataIntegrityViolationException.class);
    }
}
