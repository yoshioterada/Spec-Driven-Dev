package com.skishop.platform.usermanagement.domain.repository;

import com.skishop.platform.usermanagement.domain.model.RoleAudit;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoleAuditRepository extends JpaRepository<RoleAudit, String> {

    List<RoleAudit> findByRoleAssignmentIdOrderByOccurredAtDesc(String roleAssignmentId);
}
