package com.skishop.platform.usermanagement.support;

import com.skishop.platform.usermanagement.application.DeletePreferenceCommand;
import com.skishop.platform.usermanagement.application.UpsertPreferenceCommand;
import com.skishop.platform.usermanagement.domain.model.ProfilePreference;
import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceKey;
import com.skishop.platform.usermanagement.dto.UserPreferenceListResponse;
import com.skishop.platform.usermanagement.dto.UserPreferenceResponse;
import com.skishop.platform.usermanagement.dto.UserPreferenceUpdateRequest;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class UserPreferenceMapper {

    public UserPreferenceResponse toResponse(ProfilePreference preference) {
        return new UserPreferenceResponse(
                preference.getKey().name(),
                preference.getValue(),
                preference.getClassification() != null ? preference.getClassification().name() : null,
                preference.getSource(),
                preference.getCreatedAt(),
                preference.getUpdatedAt());
    }

    public UserPreferenceListResponse toListResponse(List<ProfilePreference> preferences) {
        return new UserPreferenceListResponse(preferences.stream().map(this::toResponse).collect(Collectors.toList()));
    }

    public UpsertPreferenceCommand toUpsertCommand(
            ProfilePreferenceKey key,
            UserPreferenceUpdateRequest request,
            String correlationId,
            String traceId) {
        return new UpsertPreferenceCommand(
                key,
                request.value(),
                normalizeSource(request.source()),
                request.classification(),
                request.actorId(),
                correlationId,
                traceId);
    }

    public DeletePreferenceCommand toDeleteCommand(
            ProfilePreferenceKey key,
            String idempotencyKey,
            String actorId,
            String source,
            String correlationId,
            String traceId) {
        return new DeletePreferenceCommand(
                idempotencyKey,
                key,
                actorId,
                normalizeSource(source),
                correlationId,
                traceId);
    }

    private String normalizeSource(String source) {
        return source == null ? "unknown" : source.trim().toLowerCase(Locale.ROOT);
    }
}
