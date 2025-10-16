package com.skishop.platform.usermanagement.domain.repository;

import com.skishop.platform.usermanagement.domain.model.RoleApproval;
import com.skishop.platform.usermanagement.domain.model.RoleApprovalStatus;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RoleApprovalRepository extends JpaRepository<RoleApproval, String> {

    List<RoleApproval> findByRoleAssignmentIdOrderByRequestedAtDesc(String roleAssignmentId);

    Optional<RoleApproval> findFirstByRoleAssignmentIdAndStatusInOrderByRequestedAtDesc(
            String roleAssignmentId, List<RoleApprovalStatus> statuses);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update RoleApproval ra set ra.status = :status, ra.decisionAt = :decisionAt where ra.id = :id")
    int updateStatus(
            @Param("id") String approvalId,
            @Param("status") RoleApprovalStatus status,
            @Param("decisionAt") OffsetDateTime decisionAt);
}
