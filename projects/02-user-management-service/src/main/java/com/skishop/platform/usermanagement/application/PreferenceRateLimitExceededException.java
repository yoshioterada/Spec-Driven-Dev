package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceKey;
import java.time.Duration;

public class PreferenceRateLimitExceededException extends RuntimeException {

    private final String profileId;
    private final ProfilePreferenceKey key;
    private final String source;
    private final String actorId;
    private final Duration retryAfter;

    public PreferenceRateLimitExceededException(
            String profileId,
            ProfilePreferenceKey key,
            String source,
            String actorId,
            Duration retryAfter) {
        super("Preference write rate limit exceeded for key " + key.name());
        this.profileId = profileId;
        this.key = key;
        this.source = source;
        this.actorId = actorId;
        this.retryAfter = retryAfter;
    }

    public String getProfileId() {
        return profileId;
    }

    public ProfilePreferenceKey getKey() {
        return key;
    }

    public String getSource() {
        return source;
    }

    public String getActorId() {
        return actorId;
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }
}
