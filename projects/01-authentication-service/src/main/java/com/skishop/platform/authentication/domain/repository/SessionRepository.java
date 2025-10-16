package com.skishop.platform.authentication.domain.repository;

import com.skishop.platform.authentication.domain.model.AuthSession;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SessionRepository extends JpaRepository<AuthSession, String> {

    Optional<AuthSession> findByIdAndRevokedFalse(String id);

    List<AuthSession> findByUserIdAndRevokedFalseOrderByIssuedAtDesc(String userId);

    boolean existsByUserIdAndRevokedFalse(String userId);

    List<AuthSession> findByUserId(String userId);
}
