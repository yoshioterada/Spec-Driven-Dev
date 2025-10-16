package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceKey;

public class PreferenceIdempotencyMismatchException extends RuntimeException {

    private final String profileId;
    private final ProfilePreferenceKey key;

    PreferenceIdempotencyMismatchException(String profileId, ProfilePreferenceKey key) {
        super("Idempotency-Key has already been used with different request payload");
        this.profileId = profileId;
        this.key = key;
    }

    public String getProfileId() {
        return profileId;
    }

    public ProfilePreferenceKey getKey() {
        return key;
    }
}
