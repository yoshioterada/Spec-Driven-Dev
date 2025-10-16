package com.skishop.platform.usermanagement.infrastructure.batch;

import com.skishop.platform.usermanagement.config.PrivacyBatchProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ProfileAnonymizationScheduler {

    private static final Logger log = LoggerFactory.getLogger(ProfileAnonymizationScheduler.class);

    private final JobLauncher jobLauncher;
    private final Job profileAnonymizationJob;
    private final PrivacyBatchProperties properties;
    private final Clock clock;

    public ProfileAnonymizationScheduler(
            JobLauncher jobLauncher, Job profileAnonymizationJob, PrivacyBatchProperties properties, Clock clock) {
        this.jobLauncher = jobLauncher;
        this.profileAnonymizationJob = profileAnonymizationJob;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${privacy.batch.schedule-interval:PT15M}")
    public void launchAnonymizationJob() {
        if (!properties.isEnabled()) {
            return;
        }
        try {
            JobParameters parameters = new JobParametersBuilder()
                    .addString("runId", UUID.randomUUID().toString())
                    .addLong("scheduledAt", Instant.now(clock).toEpochMilli())
                    .toJobParameters();
            jobLauncher.run(profileAnonymizationJob, parameters);
        } catch (Exception ex) {
            log.error("Failed to launch profile anonymization job", ex);
        }
    }
}
