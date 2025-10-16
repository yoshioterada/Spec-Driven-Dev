package com.skishop.platform.usermanagement.domain.repository;

import com.skishop.platform.usermanagement.domain.idempotency.ProfileCreationRequest;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProfileCreationRequestRepository extends JpaRepository<ProfileCreationRequest, String> {

    Optional<ProfileCreationRequest> findByRequestHash(String requestHash);
}
