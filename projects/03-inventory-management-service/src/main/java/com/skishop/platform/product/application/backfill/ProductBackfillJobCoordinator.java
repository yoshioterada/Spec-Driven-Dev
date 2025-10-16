package com.skishop.platform.product.application.backfill;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.repository.JobRestartException;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.context.event.EventListener;

public class ProductBackfillJobCoordinator {

    private static final Logger log = LoggerFactory.getLogger(ProductBackfillJobCoordinator.class);
    private static final String JOB_NAME = "productCatalogBackfillJob";

    private final JobLauncher jobLauncher;
    private final JobExplorer jobExplorer;
    private final Job backfillJob;
    private final Clock clock;
    private final MeterRegistry meterRegistry;
    private final Timer jobTimer;
    private final Counter jobSuccessCounter;
    private final Counter jobFailureCounter;
    private final AtomicLong lastSuccessEpoch;
    private final AtomicLong lastFailureEpoch;

    public ProductBackfillJobCoordinator(
            JobLauncher jobLauncher,
            JobExplorer jobExplorer,
            Job backfillJob,
            Clock clock,
            MeterRegistry meterRegistry) {
        this.jobLauncher = jobLauncher;
        this.jobExplorer = jobExplorer;
        this.backfillJob = backfillJob;
        this.clock = clock;
        this.meterRegistry = meterRegistry;
        this.jobTimer = meterRegistry.timer("inventory.product.backfill.job.duration");
        this.jobSuccessCounter = meterRegistry.counter("inventory.product.backfill.job.success.count");
        this.jobFailureCounter = meterRegistry.counter("inventory.product.backfill.job.failure.count");
        AtomicLong successGauge = meterRegistry.gauge("inventory.product.backfill.last.success.epoch", new AtomicLong(0L));
        AtomicLong failureGauge = meterRegistry.gauge("inventory.product.backfill.last.failure.epoch", new AtomicLong(0L));
        this.lastSuccessEpoch = successGauge != null ? successGauge : new AtomicLong(0L);
        this.lastFailureEpoch = failureGauge != null ? failureGauge : new AtomicLong(0L);
    }

    public void runInitialBackfill() {
        if (isJobRunning()) {
            log.info("Product catalog backfill already running; skipping duplicate invocation.");
            return;
        }

        JobParameters parameters = new JobParametersBuilder()
                .addString("runId", UUID.randomUUID().toString())
                .addLong("requestedAt", clock.millis())
                .toJobParameters();

        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            JobExecution execution = jobLauncher.run(backfillJob, parameters);
            sample.stop(jobTimer);
            jobSuccessCounter.increment();
            lastSuccessEpoch.set(clock.instant().getEpochSecond());
            log.info(
                    "Product catalog backfill completed with status={} id={}",
                    execution.getStatus(),
                    execution.getJobId());
        } catch (JobExecutionAlreadyRunningException ex) {
            sample.stop(jobTimer);
            log.info("Product catalog backfill already running (race detected)");
        } catch (JobInstanceAlreadyCompleteException ex) {
            sample.stop(jobTimer);
            log.info("Product catalog backfill instance already completed; ignoring re-run request");
        } catch (JobRestartException ex) {
            sample.stop(jobTimer);
            log.warn("Product catalog backfill restart conflict: {}", ex.getMessage());
        } catch (Exception ex) {
            sample.stop(jobTimer);
            jobFailureCounter.increment();
            lastFailureEpoch.set(clock.instant().getEpochSecond());
            log.error("Product catalog backfill failed: {}", ex.getMessage(), ex);
            throw new IllegalStateException("Backfill job execution failed", ex);
        }
    }

    @EventListener
    public void onCatalogSnapshotRequested(CatalogSnapshotRequestedEvent event) {
        log.info("Catalog snapshot requested via reason={}; launching backfill job", event.reason());
        runInitialBackfill();
    }

    private boolean isJobRunning() {
        Set<JobExecution> executions = jobExplorer.findRunningJobExecutions(JOB_NAME);
        return executions != null && !executions.isEmpty();
    }
}
