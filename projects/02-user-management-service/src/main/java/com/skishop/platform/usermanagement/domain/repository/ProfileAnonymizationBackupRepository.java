package com.skishop.platform.usermanagement.domain.repository;

import com.skishop.platform.usermanagement.domain.model.ProfileAnonymizationBackup;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProfileAnonymizationBackupRepository extends JpaRepository<ProfileAnonymizationBackup, String> {

    Optional<ProfileAnonymizationBackup> findByBackupCode(String backupCode);

    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from ProfileAnonymizationBackup b where b.backupCode = :code")
    Optional<ProfileAnonymizationBackup> lockByCode(@Param("code") String backupCode);

    List<ProfileAnonymizationBackup> findByExpiresAtBefore(OffsetDateTime boundary);

    long countByExpiresAtAfter(OffsetDateTime reference);
}
