package com.skishop.platform.usermanagement.support;

import com.skishop.platform.usermanagement.application.CreateProfileCommand;
import com.skishop.platform.usermanagement.application.ProfileView;
import com.skishop.platform.usermanagement.application.RequestProfileDeletionCommand;
import com.skishop.platform.usermanagement.application.UpdateProfileCommand;
import com.skishop.platform.usermanagement.domain.model.Profile;
import com.skishop.platform.usermanagement.dto.UserProfileRequest;
import com.skishop.platform.usermanagement.dto.UserProfileResponse;
import java.util.Locale;
import org.springframework.stereotype.Component;

@Component
public class UserProfileMapper {

    public UserProfileResponse toResponse(Profile profile) {
        return new UserProfileResponse(
                profile.getId(),
                profile.getFirstName(),
                profile.getLastName(),
                profile.getEmail(),
                profile.getLocale().toLanguageTag(),
                profile.isMarketingOptIn(),
                profile.getCreatedAt(),
                profile.getUpdatedAt(),
                profile.getVersion(),
                null,
                false);
    }

    public UserProfileResponse toResponse(ProfileView view) {
        return new UserProfileResponse(
                view.userId(),
                view.firstName(),
                view.lastName(),
                view.email(),
                view.locale(),
                view.marketingOptIn(),
                view.createdAt(),
                view.updatedAt(),
                view.version(),
                view.lastAuthenticatedAt(),
                view.fromCache());
    }

    public CreateProfileCommand toCreateCommand(UserProfileRequest request, String correlationId, String traceId) {
        return new CreateProfileCommand(
                request.firstName(),
                request.lastName(),
                request.email(),
                Locale.forLanguageTag(request.locale()),
                request.marketingOptIn(),
                correlationId,
                traceId);
    }

    public UpdateProfileCommand toUpdateCommand(UserProfileRequest request, String correlationId, String traceId) {
        return new UpdateProfileCommand(
                request.firstName(),
                request.lastName(),
                request.email(),
                Locale.forLanguageTag(request.locale()),
                request.marketingOptIn(),
                correlationId,
                traceId);
    }

    public RequestProfileDeletionCommand toDeletionCommand(
            String requestedBy, String reason, String correlationId, String traceId) {
        return new RequestProfileDeletionCommand(requestedBy, reason, correlationId, traceId);
    }
}
