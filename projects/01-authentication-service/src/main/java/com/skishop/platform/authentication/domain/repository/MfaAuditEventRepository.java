package com.skishop.platform.authentication.domain.repository;

import com.skishop.platform.authentication.domain.model.MfaAuditEvent;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MfaAuditEventRepository extends JpaRepository<MfaAuditEvent, String> {

    List<MfaAuditEvent> findByUserIdOrderByOccurredAtDesc(String userId);
}
