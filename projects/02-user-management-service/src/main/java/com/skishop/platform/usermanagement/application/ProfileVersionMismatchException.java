package com.skishop.platform.usermanagement.application;

public class ProfileVersionMismatchException extends RuntimeException {

    private final String profileId;
    private final long expected;
    private final long actual;

    ProfileVersionMismatchException(String profileId, long expected, long actual) {
        super("ETag mismatch for profile %s. Expected %d but found %d.".formatted(profileId, expected, actual));
        this.profileId = profileId;
        this.expected = expected;
        this.actual = actual;
    }

    public String profileId() {
        return profileId;
    }

    public long expected() {
        return expected;
    }

    public long actual() {
        return actual;
    }
}
