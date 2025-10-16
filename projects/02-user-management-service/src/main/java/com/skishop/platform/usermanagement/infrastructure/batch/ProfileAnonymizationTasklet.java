package com.skishop.platform.usermanagement.infrastructure.batch;

import com.github.f4b6a3.ulid.UlidCreator;
import com.skishop.platform.usermanagement.application.ProfileAnonymizationService;
import com.skishop.platform.usermanagement.config.PrivacyBatchProperties;
import com.skishop.platform.usermanagement.domain.model.ProfileDeletionRequest;
import com.skishop.platform.usermanagement.domain.model.ProfileDeletionStatus;
import com.skishop.platform.usermanagement.domain.repository.ProfileDeletionRequestRepository;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.data.domain.PageRequest;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

@Component
public class ProfileAnonymizationTasklet implements Tasklet {

    private static final Logger log = LoggerFactory.getLogger(ProfileAnonymizationTasklet.class);

    private final ProfileDeletionRequestRepository deletionRequestRepository;
    private final ProfileAnonymizationService anonymizationService;
    private final PrivacyBatchProperties batchProperties;
    private final MeterRegistry meterRegistry;
    private final Counter successCounter;
    private final Counter failureCounter;
    private final Timer executionTimer;
    private final AtomicInteger backlogGauge;

    public ProfileAnonymizationTasklet(
            ProfileDeletionRequestRepository deletionRequestRepository,
            ProfileAnonymizationService anonymizationService,
            PrivacyBatchProperties batchProperties,
            MeterRegistry meterRegistry) {
        this.deletionRequestRepository = deletionRequestRepository;
        this.anonymizationService = anonymizationService;
        this.batchProperties = batchProperties;
        this.meterRegistry = meterRegistry;
        this.successCounter = meterRegistry.counter("user.anonymization.processed", "result", "success");
        this.failureCounter = meterRegistry.counter("user.anonymization.processed", "result", "failure");
        this.executionTimer = meterRegistry.timer("user.anonymization.batch.duration");
        this.backlogGauge = meterRegistry.gauge("user.anonymization.queue.size", new AtomicInteger(0));
    }

    @Override
    @Transactional
    public RepeatStatus execute(@NonNull StepContribution contribution, @NonNull ChunkContext chunkContext) {
        int chunkSize = Math.max(1, batchProperties.getChunkSize());
        List<ProfileDeletionRequest> requests = deletionRequestRepository
                .findByStatusOrderByRequestedAtAsc(
                        ProfileDeletionStatus.REQUESTED, PageRequest.of(0, chunkSize));
        if (requests.isEmpty()) {
            if (backlogGauge != null) {
                backlogGauge.set(0);
            }
            return RepeatStatus.FINISHED;
        }

        if (backlogGauge != null) {
            long backlogCount = deletionRequestRepository.countByStatus(ProfileDeletionStatus.REQUESTED);
            backlogGauge.set(Math.toIntExact(Math.min(backlogCount, Integer.MAX_VALUE)));
        }

        String batchId = UlidCreator.getMonotonicUlid().toString();
        Timer.Sample sample = Timer.start(meterRegistry);

        for (ProfileDeletionRequest request : requests) {
            try {
                request.markProcessing(batchId);
                deletionRequestRepository.save(request);

                anonymizationService.anonymize(request, batchId);
                deletionRequestRepository.save(request);
                successCounter.increment();
            } catch (Exception ex) {
                log.error("Failed to anonymize profile {}: {}", request.getProfile().getId(), ex.getMessage(), ex);
                request.markFailed(truncateError(ex.getMessage()));
                deletionRequestRepository.save(request);
                failureCounter.increment();
            }
        }

        sample.stop(executionTimer);

        contribution.incrementWriteCount(requests.size());
        return requests.size() >= chunkSize ? RepeatStatus.CONTINUABLE : RepeatStatus.FINISHED;
    }

    private String truncateError(String message) {
        if (message == null) {
            return "Unknown error";
        }
        return message.length() > 512 ? message.substring(0, 512) : message;
    }
}
