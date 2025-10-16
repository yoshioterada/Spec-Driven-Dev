package com.skishop.platform.usermanagement.domain.repository;

import com.skishop.platform.usermanagement.domain.model.ProfileDeletionRequest;
import com.skishop.platform.usermanagement.domain.model.ProfileDeletionStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProfileDeletionRequestRepository extends JpaRepository<ProfileDeletionRequest, String> {

    Optional<ProfileDeletionRequest> findByProfileIdAndStatusIn(String profileId, List<ProfileDeletionStatus> statuses);

    List<ProfileDeletionRequest> findByStatusOrderByRequestedAtAsc(ProfileDeletionStatus status, Pageable pageable);

    long countByStatus(ProfileDeletionStatus status);
}
