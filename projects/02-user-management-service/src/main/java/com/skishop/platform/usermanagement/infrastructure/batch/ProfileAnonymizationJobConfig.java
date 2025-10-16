package com.skishop.platform.usermanagement.infrastructure.batch;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.VirtualThreadTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
public class ProfileAnonymizationJobConfig {

    @Bean
    public Job profileAnonymizationJob(JobRepository jobRepository, Step profileAnonymizationStep) {
        return new JobBuilder("profileAnonymizationJob", jobRepository)
                .start(profileAnonymizationStep)
                .build();
    }

    @Bean
    public Step profileAnonymizationStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            ProfileAnonymizationTasklet tasklet,
        @Qualifier("privacyBatchTaskExecutor") TaskExecutor privacyBatchTaskExecutor) {
        return new StepBuilder("profileAnonymizationStep", jobRepository)
                .tasklet(tasklet, transactionManager)
                .taskExecutor(privacyBatchTaskExecutor)
                .build();
    }

    @Bean
    public TaskExecutor privacyBatchTaskExecutor() {
        return new VirtualThreadTaskExecutor("privacy-batch-");
    }
}
