package com.skishop.platform.authentication.controller;

import com.skishop.platform.authentication.application.MfaCommandService;
import com.skishop.platform.authentication.dto.FidoRegistrationFinishRequest;
import com.skishop.platform.authentication.dto.MfaEnrollRequest;
import com.skishop.platform.authentication.dto.MfaEnrollResponse;
import com.skishop.platform.authentication.dto.MfaVerifyRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth/mfa")
@Validated
public class MfaController {

    private static final Logger log = LoggerFactory.getLogger(MfaController.class);

    private final MfaCommandService mfaCommandService;

    public MfaController(MfaCommandService mfaCommandService) {
        this.mfaCommandService = mfaCommandService;
    }

    @PostMapping("/enrol")
    public ResponseEntity<?> enrol(
            @RequestHeader(name = "X-Authenticated-User", required = false) String authenticatedUserId,
            @Valid @RequestBody MfaEnrollRequest request) {
        log.info("Received MFA enrolment request for methodType={} actor={}", request.methodType(), authenticatedUserId);
        if (!StringUtils.hasText(authenticatedUserId)) {
            return ResponseEntity.badRequest()
                    .body(problem(HttpStatus.BAD_REQUEST, "Missing principal",
                            "X-Authenticated-User header is required for MFA enrolment."));
        }

        MfaEnrollResponse response = mfaCommandService.enrol(authenticatedUserId, request, authenticatedUserId);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/enrol/fido/finish")
    public ResponseEntity<?> completeFidoEnrolment(
            @RequestHeader(name = "X-Authenticated-User", required = false) String authenticatedUserId,
            @Valid @RequestBody FidoRegistrationFinishRequest request) {
        log.info("Received FIDO enrolment completion request for methodId={} actor={}", request.methodId(),
                authenticatedUserId);
        if (!StringUtils.hasText(authenticatedUserId)) {
            return ResponseEntity.badRequest()
                    .body(problem(HttpStatus.BAD_REQUEST, "Missing principal",
                            "X-Authenticated-User header is required for FIDO enrolment completion."));
        }

        mfaCommandService.completeFidoRegistration(authenticatedUserId, request, authenticatedUserId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/verify")
    public ResponseEntity<?> verify(
            @RequestHeader(name = "X-Authenticated-User", required = false) String authenticatedUserId,
            @Valid @RequestBody MfaVerifyRequest request) {
        log.info("Received MFA verification request for methodId={} actor={}", request.methodId(), authenticatedUserId);
        if (!StringUtils.hasText(authenticatedUserId)) {
            return ResponseEntity.badRequest()
                    .body(problem(HttpStatus.BAD_REQUEST, "Missing principal",
                            "X-Authenticated-User header is required for MFA verification."));
        }

        mfaCommandService.verify(authenticatedUserId, request, authenticatedUserId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{methodId}")
    public ResponseEntity<?> delete(
            @RequestHeader(name = "X-Authenticated-User", required = false) String authenticatedUserId,
            @RequestHeader(name = "X-Admin-Override", required = false) Boolean adminOverride,
            @PathVariable String methodId) {
        log.info("Received MFA removal request for methodId={} actor={} adminOverride={}", methodId,
                authenticatedUserId, adminOverride);
        if (!StringUtils.hasText(authenticatedUserId)) {
            return ResponseEntity.badRequest()
                    .body(problem(HttpStatus.BAD_REQUEST, "Missing principal",
                            "X-Authenticated-User header is required to remove MFA."));
        }

        boolean override = Boolean.TRUE.equals(adminOverride);
        mfaCommandService.disable(authenticatedUserId, methodId, authenticatedUserId, override);
        return ResponseEntity.noContent().build();
    }

    private ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        problem.setTitle(title);
        problem.setDetail(detail);
        problem.setProperty("category", "MFA");
        return problem;
    }
}
