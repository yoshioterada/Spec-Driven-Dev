package com.skishop.platform.usermanagement.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "privacy.batch")
public class PrivacyBatchProperties {

    private boolean enabled = true;
    private int chunkSize = 25;
    private int maxRetries = 3;
    private Duration scheduleInterval = Duration.ofMinutes(15);
    private Duration backupRetention = Duration.ofHours(720);

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getChunkSize() {
        return chunkSize;
    }

    public void setChunkSize(int chunkSize) {
        this.chunkSize = chunkSize;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    public Duration getScheduleInterval() {
        return scheduleInterval;
    }

    public void setScheduleInterval(Duration scheduleInterval) {
        this.scheduleInterval = scheduleInterval;
    }

    public Duration getBackupRetention() {
        return backupRetention;
    }

    public void setBackupRetention(Duration backupRetention) {
        this.backupRetention = backupRetention;
    }
}
