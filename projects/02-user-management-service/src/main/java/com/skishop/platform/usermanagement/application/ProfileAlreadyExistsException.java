package com.skishop.platform.usermanagement.application;

public class ProfileAlreadyExistsException extends RuntimeException {

    private final String profileId;
    private final String email;

    ProfileAlreadyExistsException(String profileId, String email) {
        super("Profile already exists for email " + email);
        this.profileId = profileId;
        this.email = email;
    }

    ProfileAlreadyExistsException(String profileId, String email, Throwable cause) {
        super("Profile already exists for email " + email, cause);
        this.profileId = profileId;
        this.email = email;
    }

    public String profileId() {
        return profileId;
    }

    public String email() {
        return email;
    }
}
