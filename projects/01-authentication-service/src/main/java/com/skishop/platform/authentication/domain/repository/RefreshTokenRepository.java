package com.skishop.platform.authentication.domain.repository;

import com.skishop.platform.authentication.domain.model.RefreshToken;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, String> {

    Optional<RefreshToken> findByJwtId(String jwtId);

    List<RefreshToken> findBySessionId(String sessionId);
}
