package com.skishop.platform.usermanagement.domain.repository;

import com.skishop.platform.usermanagement.domain.model.ProfileContact;
import com.skishop.platform.usermanagement.domain.model.ProfileContactChannel;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProfileContactRepository extends JpaRepository<ProfileContact, String> {

    List<ProfileContact> findByProfileId(String profileId);

    Optional<ProfileContact> findByProfileIdAndChannelType(String profileId, ProfileContactChannel channelType);
}
