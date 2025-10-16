package com.skishop.platform.usermanagement.infrastructure.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.usermanagement.application.ProfileAnonymizationService;
import com.skishop.platform.usermanagement.domain.model.Profile;
import com.skishop.platform.usermanagement.domain.model.ProfileDeletionRequest;
import com.skishop.platform.usermanagement.domain.model.ProfileDeletionStatus;
import com.skishop.platform.usermanagement.domain.repository.ProfileDeletionRequestRepository;
import com.skishop.platform.usermanagement.domain.repository.ProfileRepository;
import com.skishop.platform.usermanagement.support.AbstractIntegrationTest;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.test.JobLauncherTestUtils;
import org.springframework.batch.test.context.SpringBatchTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.Mockito;

@SpringBootTest
@SpringBatchTest
class ProfileAnonymizationTaskletFailureIT extends AbstractIntegrationTest {

    @Autowired
    private JobLauncherTestUtils jobLauncherTestUtils;

    @Autowired
    private ProfileRepository profileRepository;

    @Autowired
    private ProfileDeletionRequestRepository deletionRequestRepository;

    @Autowired
    private ProfileAnonymizationTasklet profileAnonymizationTasklet;

    private Profile profile;
    private ProfileDeletionRequest request;
    private ProfileAnonymizationService originalService;

    @BeforeEach
    void setUp() {
        profile = new Profile(
                UlidCreator.getMonotonicUlid().toString(),
                "Failure",
                "Case",
                "failure.case@example.com",
                Locale.US,
                true);
        profileRepository.save(profile);

        request = new ProfileDeletionRequest(
                UlidCreator.getMonotonicUlid().toString(),
                profile,
                "privacy-agent",
                "failure simulation");
        deletionRequestRepository.save(request);

    originalService = (ProfileAnonymizationService) ReflectionTestUtils.getField(
        profileAnonymizationTasklet, "anonymizationService");

    ProfileAnonymizationService failingService = Mockito.mock(ProfileAnonymizationService.class);
        doThrow(new IllegalStateException("encryption failure"))
                .when(failingService)
                .anonymize(any(ProfileDeletionRequest.class), anyString());
        ReflectionTestUtils.setField(profileAnonymizationTasklet, "anonymizationService", failingService);
    }

    @Test
    void anonymizationFailureMarksRequestAsFailed() throws Exception {
        jobLauncherTestUtils.launchStep("profileAnonymizationStep");

        ProfileDeletionRequest reloaded = deletionRequestRepository.findById(request.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(ProfileDeletionStatus.FAILED);
        assertThat(reloaded.getLastError()).contains("encryption failure".substring(0, 18));
        assertThat(reloaded.getProcessedAt()).isNotNull();
    }

    @AfterEach
    void tearDown() {
        if (originalService != null) {
            ReflectionTestUtils.setField(profileAnonymizationTasklet, "anonymizationService", originalService);
        }
    }
}
