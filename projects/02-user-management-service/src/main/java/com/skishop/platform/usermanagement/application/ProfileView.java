package com.skishop.platform.usermanagement.application;

import com.skishop.platform.usermanagement.domain.model.Profile;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Objects;

public record ProfileView(
        String userId,
        String firstName,
        String lastName,
        String email,
        String locale,
        boolean marketingOptIn,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        OffsetDateTime lastAuthenticatedAt,
        long version,
        boolean fromCache
) {

    public ProfileView {
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(firstName, "firstName must not be null");
        Objects.requireNonNull(lastName, "lastName must not be null");
        Objects.requireNonNull(email, "email must not be null");
        Objects.requireNonNull(locale, "locale must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }

    public static ProfileView from(Profile profile, OffsetDateTime lastAuthenticatedAt) {
        return new ProfileView(
                profile.getId(),
                profile.getFirstName(),
                profile.getLastName(),
                profile.getEmail(),
                profile.getLocale().toLanguageTag(),
                profile.isMarketingOptIn(),
                profile.getCreatedAt(),
                profile.getUpdatedAt(),
                lastAuthenticatedAt,
                profile.getVersion(),
                false);
    }

    public ProfileView withLocale(Locale locale) {
        return new ProfileView(
                userId,
                firstName,
                lastName,
                email,
                locale.toLanguageTag(),
                marketingOptIn,
                createdAt,
                updatedAt,
                lastAuthenticatedAt,
                version,
                fromCache);
    }

    public ProfileView withFromCache(boolean cacheFlag) {
        if (cacheFlag == fromCache) {
            return this;
        }
        return new ProfileView(
                userId,
                firstName,
                lastName,
                email,
                locale,
                marketingOptIn,
                createdAt,
                updatedAt,
                lastAuthenticatedAt,
                version,
                cacheFlag);
    }

    public ProfileView withLastAuthenticatedAt(OffsetDateTime lastAuthenticatedAt) {
        return new ProfileView(
                userId,
                firstName,
                lastName,
                email,
                locale,
                marketingOptIn,
                createdAt,
                updatedAt,
                lastAuthenticatedAt,
                version,
                fromCache);
    }
}
