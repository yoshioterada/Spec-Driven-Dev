package com.skishop.platform.usermanagement.controller;

import com.skishop.platform.usermanagement.application.MissingIdempotencyKeyException;
import com.skishop.platform.usermanagement.application.PreferenceApplicationService;
import com.skishop.platform.usermanagement.application.PreferenceDeleteResult;
import com.skishop.platform.usermanagement.application.PreferenceOperationResult;
import com.skishop.platform.usermanagement.domain.model.ProfilePreferenceKey;
import com.skishop.platform.usermanagement.dto.UserPreferenceDeleteRequest;
import com.skishop.platform.usermanagement.dto.UserPreferenceListResponse;
import com.skishop.platform.usermanagement.dto.UserPreferenceResponse;
import com.skishop.platform.usermanagement.dto.UserPreferenceUpdateRequest;
import com.skishop.platform.usermanagement.support.UserPreferenceMapper;
import jakarta.validation.Valid;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/users/{userId}/preferences", produces = MediaType.APPLICATION_JSON_VALUE)
public class UserPreferenceController {

    private final PreferenceApplicationService preferenceApplicationService;
    private final UserPreferenceMapper mapper;

    public UserPreferenceController(
            PreferenceApplicationService preferenceApplicationService, UserPreferenceMapper mapper) {
        this.preferenceApplicationService = preferenceApplicationService;
        this.mapper = mapper;
    }

    @GetMapping
    public ResponseEntity<UserPreferenceListResponse> listPreferences(@PathVariable("userId") String userId) {
        return ResponseEntity.ok(mapper.toListResponse(preferenceApplicationService.list(userId)));
    }

    @PutMapping(path = "/{key}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<UserPreferenceResponse> upsertPreference(
            @PathVariable("userId") String userId,
            @PathVariable("key") String key,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(name = "X-Correlation-Id", required = false) String correlationId,
            @RequestHeader(name = "X-Trace-Id", required = false) String traceId,
            @Valid @RequestBody UserPreferenceUpdateRequest request) {
        requireIdempotencyKey(idempotencyKey);
        ProfilePreferenceKey resolvedKey = resolveKey(key);
        PreferenceOperationResult result = preferenceApplicationService.upsert(
                userId, mapper.toUpsertCommand(resolvedKey, request, correlationId, traceId));
        UserPreferenceResponse response = mapper.toResponse(result.preference());
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status)
                .header("Idempotency-Key", idempotencyKey)
                .header("Idempotency-Replayed", Boolean.toString(!result.created()))
                .body(response);
    }

    @DeleteMapping(path = "/{key}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> deletePreference(
            @PathVariable("userId") String userId,
            @PathVariable("key") String key,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(name = "X-Correlation-Id", required = false) String correlationId,
            @RequestHeader(name = "X-Trace-Id", required = false) String traceId,
            @Valid @RequestBody UserPreferenceDeleteRequest request) {
        requireIdempotencyKey(idempotencyKey);
        ProfilePreferenceKey resolvedKey = resolveKey(key);
    PreferenceDeleteResult result = preferenceApplicationService.delete(
        userId,
        mapper.toDeleteCommand(
            resolvedKey, idempotencyKey, request.actorId(), request.source(), correlationId, traceId));

    ResponseEntity.HeadersBuilder<?> builder = result.replayed() ? ResponseEntity.ok() : ResponseEntity.noContent();
    return builder
        .header("Idempotency-Key", idempotencyKey)
        .header("Idempotency-Replayed", Boolean.toString(result.replayed()))
        .build();
    }

    private static ProfilePreferenceKey resolveKey(String key) {
        try {
            return ProfilePreferenceKey.valueOf(key.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new UnknownPreferenceKeyException(key, ex);
        }
    }

    private static void requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new MissingIdempotencyKeyException();
        }
    }
}
