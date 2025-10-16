package com.skishop.platform.authentication.controller;

import com.skishop.platform.authentication.application.AuthCommandService;
import com.skishop.platform.authentication.application.AuthQueryService;
import com.skishop.platform.authentication.config.FeatureFlagProperties;
import com.skishop.platform.authentication.dto.AuthSessionRequest;
import com.skishop.platform.authentication.dto.RefreshSessionRequest;
import com.skishop.platform.authentication.dto.SessionIntrospectRequest;
import com.skishop.platform.authentication.dto.SessionCollection;
import com.skishop.platform.authentication.dto.TokenIntrospectionResponse;
import com.skishop.platform.authentication.dto.TokenResponse;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.util.StringUtils;

@RestController
@RequestMapping("/api/v1/auth/sessions")
@Validated
public class SessionController {

    private static final Logger log = LoggerFactory.getLogger(SessionController.class);

    private final FeatureFlagProperties featureFlags;
    private final AuthCommandService authCommandService;
    private final AuthQueryService authQueryService;

    public SessionController(FeatureFlagProperties featureFlags,
            AuthCommandService authCommandService,
            AuthQueryService authQueryService) {
        this.featureFlags = featureFlags;
        this.authCommandService = authCommandService;
        this.authQueryService = authQueryService;
    }

    @PostMapping
    public ResponseEntity<TokenResponse> createSession(
            @Valid @RequestBody AuthSessionRequest request,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestHeader(name = "X-Device-Fingerprint", required = false) String deviceFingerprint) {
        log.info("Received session creation request for redirectUri={} safeAuthEnforcementEnabled={}",
                request.redirectUri(), featureFlags.safeAuthEnforcement());
        TokenResponse response = authCommandService.createSession(request, idempotencyKey, deviceFingerprint);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .header("Pragma", "no-cache")
                .body(response);
    }

    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refreshSession(@Valid @RequestBody RefreshSessionRequest request) {
        log.info("Received refresh token request");
        TokenResponse response = authCommandService.refreshSession(request);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("Pragma", "no-cache")
                .body(response);
    }

    @DeleteMapping("/{sessionId}")
    public ResponseEntity<Void> revokeSession(@PathVariable String sessionId,
            @RequestHeader(name = "X-Authenticated-User", required = false) String authenticatedUserId,
            @RequestHeader(name = "X-Admin-Override", required = false) Boolean adminOverride) {
        log.info("Received revoke request for sessionId={}", sessionId);
        authCommandService.revokeSession(sessionId, authenticatedUserId, Boolean.TRUE.equals(adminOverride));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/self")
    public ResponseEntity<?> currentSessions(
        @RequestHeader(name = "X-Authenticated-User", required = false) String authenticatedUserId) {
        log.info("Received active session listing request for current principal");
        if (!StringUtils.hasText(authenticatedUserId)) {
            return ResponseEntity.badRequest()
                    .body(problem(HttpStatus.BAD_REQUEST, "Missing principal",
                            "X-Authenticated-User header is required to list sessions."));
        }

        SessionCollection sessions = authQueryService.currentSessions(authenticatedUserId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("Pragma", "no-cache")
                .body(sessions);
    }

    @PostMapping("/introspect")
    public ResponseEntity<TokenIntrospectionResponse> introspect(
            @Valid @RequestBody SessionIntrospectRequest request) {
        log.info("Received introspection request");
        TokenIntrospectionResponse response = authQueryService.introspect(request.token());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("Pragma", "no-cache")
                .body(response);
    }

    private ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setTitle(title);
        problem.setDetail(detail);
        problem.setProperty("safeAuthEnforcementEnabled", featureFlags.safeAuthEnforcement());
        return problem;
    }
}
