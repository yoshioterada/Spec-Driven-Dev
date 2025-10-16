package com.skishop.platform.usermanagement.domain.repository;

import com.skishop.platform.usermanagement.domain.model.ProfileSessionProjection;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProfileSessionProjectionRepository extends JpaRepository<ProfileSessionProjection, String> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update ProfileSessionProjection p set p.lastAuthenticatedAt = :lastAuth, p.updatedAt = CURRENT_TIMESTAMP where p.profileId = :profileId")
    int updateLastAuthenticatedAt(@Param("profileId") String profileId, @Param("lastAuth") OffsetDateTime lastAuthenticatedAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update ProfileSessionProjection p set p.lastFailedAt = :lastFailed, p.updatedAt = CURRENT_TIMESTAMP where p.profileId = :profileId")
    int updateLastFailedAt(@Param("profileId") String profileId, @Param("lastFailed") OffsetDateTime lastFailedAt);

    Optional<ProfileSessionProjection> findByProfileId(String profileId);
}
