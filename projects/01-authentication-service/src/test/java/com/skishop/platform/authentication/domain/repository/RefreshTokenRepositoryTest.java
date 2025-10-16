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
class RefreshTokenRepositoryTest extends PostgresTestContainer {

    @Autowired
    private SessionRepository sessionRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Test
    void shouldPersistRefreshTokenAndPreventDuplicateJwtId() {
        AuthSession session = new AuthSession();
        session.setUserId("01HAR3VQKT3W2X9B6AJ2N4PZ1Q");
        session.setDeviceHash("device-hash-unique");
        session.setScopes(Set.of("openid", "offline_access"));
        session.setIssuedAt(Instant.now().truncatedTo(ChronoUnit.MILLIS));
        session.setExpiresAt(Instant.now().plus(10, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.MILLIS));
        sessionRepository.saveAndFlush(session);

        RefreshToken refreshTokenOne = new RefreshToken();
        refreshTokenOne.setSession(session);
        refreshTokenOne.setJwtId("jwt-shared");
        refreshTokenOne.setExpiresAt(Instant.now().plus(14, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MILLIS));
        refreshTokenRepository.saveAndFlush(refreshTokenOne);

        assertThat(refreshTokenRepository.findByJwtId("jwt-shared")).isPresent();

        RefreshToken refreshTokenTwo = new RefreshToken();
        refreshTokenTwo.setSession(session);
        refreshTokenTwo.setJwtId("jwt-shared");
        refreshTokenTwo.setExpiresAt(Instant.now().plus(14, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MILLIS));

        assertThatThrownBy(() -> {
            refreshTokenRepository.save(refreshTokenTwo);
            refreshTokenRepository.flush();
        }).isInstanceOf(DataIntegrityViolationException.class);
    }
}
