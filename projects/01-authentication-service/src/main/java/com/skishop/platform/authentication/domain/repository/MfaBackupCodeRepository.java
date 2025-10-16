package com.skishop.platform.authentication.domain.repository;

import com.skishop.platform.authentication.domain.model.MfaBackupCode;
import com.skishop.platform.authentication.domain.model.MfaMethod;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MfaBackupCodeRepository extends JpaRepository<MfaBackupCode, String> {

    List<MfaBackupCode> findByMethodAndUsedFalse(MfaMethod method);

    Optional<MfaBackupCode> findByMethodAndCodeHash(MfaMethod method, String codeHash);
}
