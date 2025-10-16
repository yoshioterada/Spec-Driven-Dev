package com.skishop.platform.usermanagement.domain.repository;

import com.skishop.platform.usermanagement.domain.model.Profile;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProfileRepository extends JpaRepository<Profile, String> {

    Optional<Profile> findByEmail(String email);
}
