package com.skishop.platform.usermanagement.domain.repository;

import com.skishop.platform.usermanagement.domain.model.ProfilePreference;
import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceKey;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProfilePreferenceRepository extends JpaRepository<ProfilePreference, String> {

    List<ProfilePreference> findByProfileIdOrderByKeyAsc(String profileId);

    Optional<ProfilePreference> findByProfileIdAndKey(String profileId, ProfilePreferenceKey key);
}
