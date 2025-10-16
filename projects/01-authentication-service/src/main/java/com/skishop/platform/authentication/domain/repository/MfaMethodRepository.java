package com.skishop.platform.authentication.domain.repository;

import com.skishop.platform.authentication.domain.model.MfaMethod;
import com.skishop.platform.authentication.domain.model.MfaMethodType;
import com.skishop.platform.authentication.domain.model.MfaStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MfaMethodRepository extends JpaRepository<MfaMethod, String> {

    Optional<MfaMethod> findByIdAndUserId(String id, String userId);

    Optional<MfaMethod> findByUserIdAndTypeAndStatusNot(String userId, MfaMethodType type, MfaStatus status);

    List<MfaMethod> findByUserIdAndStatus(String userId, MfaStatus status);

    List<MfaMethod> findByUserId(String userId);

    List<MfaMethod> findByUserIdAndStatusNot(String userId, MfaStatus status);
}
