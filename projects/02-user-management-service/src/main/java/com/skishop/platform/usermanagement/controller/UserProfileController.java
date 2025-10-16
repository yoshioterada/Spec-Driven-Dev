package com.skishop.platform.usermanagement.controller;

import com.skishop.platform.usermanagement.application.ProfileApplicationService;
import com.skishop.platform.usermanagement.application.ProfileCreationResult;
import com.skishop.platform.usermanagement.application.UpdateProfileCommand;
import com.skishop.platform.usermanagement.dto.DeleteProfileRequest;
import com.skishop.platform.usermanagement.dto.UserProfileRequest;
import com.skishop.platform.usermanagement.dto.UserProfileResponse;
import com.skishop.platform.usermanagement.support.UserProfileMapper;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/users", produces = MediaType.APPLICATION_JSON_VALUE)
public class UserProfileController {

    private static final Pattern ETAG_PATTERN = Pattern.compile("W/\"(?<version>\\d+)\"|\"(?<versionPlain>\\d+)\"");

    private final ProfileApplicationService profileApplicationService;
    private final UserProfileMapper mapper;

    public UserProfileController(ProfileApplicationService profileApplicationService, UserProfileMapper mapper) {
        this.profileApplicationService = profileApplicationService;
        this.mapper = mapper;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<UserProfileResponse> createProfile(
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(name = "X-Correlation-Id", required = false) String correlationId,
            @RequestHeader(name = "X-Trace-Id", required = false) String traceId,
            @Valid @RequestBody UserProfileRequest request) {
        ProfileCreationResult result = profileApplicationService.createProfile(
                idempotencyKey, mapper.toCreateCommand(request, correlationId, traceId));

        UserProfileResponse response = mapper.toResponse(result.profile());
        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;

        return ResponseEntity.status(status)
                .location(URI.create("/api/v1/users/" + response.userId()))
                .eTag(toWeakEtag(response.version()))
                .header("Idempotency-Replayed", Boolean.toString(result.replayed()))
        .header("X-Data-Stale", Boolean.toString(response.fromCache()))
                .body(response);
    }

    @GetMapping("/{userId}")
    public ResponseEntity<UserProfileResponse> getProfile(@PathVariable("userId") String userId) {
        UserProfileResponse response = mapper.toResponse(profileApplicationService.getProfile(userId));
        return ResponseEntity.ok()
                .eTag(toWeakEtag(response.version()))
                .header("X-Data-Stale", Boolean.toString(response.fromCache()))
                .body(response);
    }

    @PutMapping(path = "/{userId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<UserProfileResponse> updateProfile(
            @PathVariable("userId") String userId,
            @RequestHeader(name = "If-Match", required = false) String ifMatch,
            @RequestHeader(name = "X-Correlation-Id", required = false) String correlationId,
            @RequestHeader(name = "X-Trace-Id", required = false) String traceId,
            @Valid @RequestBody UserProfileRequest request) {
        long expectedVersion = parseEtag(ifMatch);
        UpdateProfileCommand command = mapper.toUpdateCommand(request, correlationId, traceId);
        UserProfileResponse response = mapper.toResponse(
                profileApplicationService.updateProfile(userId, expectedVersion, command));
        return ResponseEntity.ok()
                .eTag(toWeakEtag(response.version()))
                .header("X-Data-Stale", Boolean.toString(response.fromCache()))
                .body(response);
    }

    @DeleteMapping(path = "/{userId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> deleteProfile(
            @PathVariable("userId") String userId,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(name = "X-Correlation-Id", required = false) String correlationId,
            @RequestHeader(name = "X-Trace-Id", required = false) String traceId,
        @Valid @RequestBody DeleteProfileRequest request) {
        profileApplicationService.requestProfileDeletion(
                userId,
                idempotencyKey,
                mapper.toDeletionCommand(request.requestedBy(), request.reason(), correlationId, traceId));
        return ResponseEntity.accepted()
                .header("Deletion-Request-Queued", "true")
        .header("X-Data-Stale", "false")
                .build();
    }

    private static long parseEtag(String ifMatchHeader) {
        if (ifMatchHeader == null || ifMatchHeader.isBlank()) {
            throw new MissingIfMatchHeaderException();
        }

        Matcher matcher = ETAG_PATTERN.matcher(ifMatchHeader.trim());
        if (!matcher.matches()) {
            throw new InvalidIfMatchHeaderException(ifMatchHeader);
        }

        String version = Objects.requireNonNullElse(matcher.group("version"), matcher.group("versionPlain"));
        return Long.parseLong(version);
    }

    private static String toWeakEtag(long version) {
        return "W/\"" + version + "\"";
    }
}
