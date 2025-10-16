package com.skishop.platform.usermanagement.application;

public class ProfileNotFoundException extends RuntimeException {

    private final String profileId;

    ProfileNotFoundException(String profileId) {
        super("Profile not found: " + profileId);
        this.profileId = profileId;
    }

    public String profileId() {
        return profileId;
    }
}
