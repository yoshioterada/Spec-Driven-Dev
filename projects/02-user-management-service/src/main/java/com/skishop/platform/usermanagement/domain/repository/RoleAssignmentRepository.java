package com.skishop.platform.usermanagement.domain.repository;

import com.skishop.platform.usermanagement.domain.model.RoleAssignment;
import com.skishop.platform.usermanagement.domain.model.RoleAssignmentStatus;
import com.skishop.platform.usermanagement.domain.model.RoleType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RoleAssignmentRepository extends JpaRepository<RoleAssignment, String> {

    List<RoleAssignment> findByProfileId(String profileId);

    Optional<RoleAssignment> findByProfileIdAndRole(String profileId, RoleType role);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update RoleAssignment ra set ra.status = :status, ra.revokedBy = :actorId, ra.revokedAt = :revokedAt where ra.id = :assignmentId")
    int updateStatus(
            @Param("assignmentId") String assignmentId,
            @Param("status") RoleAssignmentStatus status,
            @Param("actorId") String actorId,
            @Param("revokedAt") OffsetDateTime revokedAt);

    Optional<RoleAssignment> findFirstByIdAndStatusIn(String id, List<RoleAssignmentStatus> statuses);
}
