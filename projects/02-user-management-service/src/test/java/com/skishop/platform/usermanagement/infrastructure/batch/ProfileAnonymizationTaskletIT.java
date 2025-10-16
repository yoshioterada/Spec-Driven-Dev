package com.skishop.platform.usermanagement.infrastructure.batch;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.usermanagement.domain.model.Profile;
import com.skishop.platform.usermanagement.domain.model.ProfileDeletionRequest;
import com.skishop.platform.usermanagement.domain.model.ProfileDeletionStatus;
import com.skishop.platform.usermanagement.domain.model.ProfilePreference;
import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceKey;
import com.skishop.platform.usermanagement.domain.model.ProfileAnonymizationBackup;
import com.skishop.platform.usermanagement.domain.repository.ProfileAnonymizationBackupRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileDeletionRequestRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfilePreferenceRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileRepository;
import com.skishop.platform.usermanagement.support.AbstractIntegrationTest;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.batch.test.JobLauncherTestUtils;
import org.springframework.batch.test.context.SpringBatchTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@SpringBatchTest
class ProfileAnonymizationTaskletIT extends AbstractIntegrationTest {

    @Autowired
    private JobLauncherTestUtils jobLauncherTestUtils;

    @Autowired
    private ProfileRepository profileRepository;

    @Autowired
    private ProfilePreferenceRepository preferenceRepository;

    @Autowired
    private ProfileDeletionRequestRepository deletionRequestRepository;

        @Autowired
        private ProfileAnonymizationBackupRepository backupRepository;

    @Test
    @Transactional
    void anonymizationJobProcessesPendingRequests() throws Exception {
        Profile profile = new Profile(
                UlidCreator.getMonotonicUlid().toString(),
                "Privacy",
                "Subject",
                "privacy.subject@example.com",
                Locale.US,
                true);
        profileRepository.save(profile);

        ProfilePreference preference = new ProfilePreference(
                UlidCreator.getMonotonicUlid().toString(),
                profile,
                ProfilePreferenceKey.MARKETING_EMAIL,
                "subscribed",
                "profile-api",
                null);
        preferenceRepository.save(preference);

        ProfileDeletionRequest request = new ProfileDeletionRequest(
                UlidCreator.getMonotonicUlid().toString(),
                profile,
                "privacy-agent",
                "forget me");
        deletionRequestRepository.save(request);

        jobLauncherTestUtils.launchStep("profileAnonymizationStep");

        Profile reloaded = profileRepository.findById(profile.getId()).orElseThrow();
        assertThat(reloaded.isAnonymized()).isTrue();
        assertThat(reloaded.getAnonymizedAt()).isNotNull();
        assertThat(reloaded.getEmail()).contains("anonymized-");
        assertThat(reloaded.isMarketingOptIn()).isFalse();

        assertThat(preferenceRepository.findByProfileIdOrderByKeyAsc(profile.getId())).isEmpty();

        ProfileDeletionRequest updatedRequest = deletionRequestRepository.findById(request.getId()).orElseThrow();
        assertThat(updatedRequest.getStatus()).isEqualTo(ProfileDeletionStatus.COMPLETED);
                assertThat(updatedRequest.getBackupCode()).isNotBlank();

                ProfileAnonymizationBackup backup = backupRepository.findByBackupCode(updatedRequest.getBackupCode()).orElseThrow();
                assertThat(backup.getProfileId()).isEqualTo(profile.getId());
                assertThat(backup.getBatchId()).isNotBlank();
                assertThat(backup.getPayloadEncrypted()).contains("privacy.subject@example.com");
                assertThat(backup.getExpiresAt()).isAfter(backup.getCreatedAt());
    }
}
