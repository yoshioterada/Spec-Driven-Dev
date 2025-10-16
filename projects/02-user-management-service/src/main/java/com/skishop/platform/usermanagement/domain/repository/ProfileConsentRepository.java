package com.skishop.platform.usermanagement.domain.repository;

import com.skishop.platform.usermanagement.domain.model.ProfileConsent;
import com.skishop.platform.usermanagement.domain.model.ProfileConsentType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProfileConsentRepository extends JpaRepository<ProfileConsent, String> {

    Optional<ProfileConsent> findFirstByProfileIdAndTypeOrderByUpdatedAtDesc(String profileId, ProfileConsentType type);
}
