package com.skishop.platform.aiadvise.controller;

import com.skishop.platform.aiadvise.dto.FeedbackAcknowledgement;
import com.skishop.platform.aiadvise.dto.FeedbackRequest;
import com.skishop.platform.aiadvise.dto.RecommendationProfileView;
import com.skishop.platform.aiadvise.service.FeedbackApplicationService;
import com.skishop.platform.aiadvise.service.ProfileManagementService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * REST controller for feedback and profile management APIs.
 */
@RestController
@RequestMapping("/api/v1/recommendations")
public class FeedbackResource {

    private static final Logger logger = LoggerFactory.getLogger(FeedbackResource.class);

    private final FeedbackApplicationService feedbackService;
    private final ProfileManagementService profileService;

    public FeedbackResource(
            FeedbackApplicationService feedbackService,
            ProfileManagementService profileService) {
        this.feedbackService = feedbackService;
        this.profileService = profileService;
    }

    /**
     * Submit feedback about a recommendation.
     */
    @PostMapping("/feedback")
    public ResponseEntity<FeedbackAcknowledgement> submitFeedback(
            @Valid @RequestBody FeedbackRequest request,
            @RequestHeader(value = "X-Customer-Hash", required = false) String customerHash) {

        logger.info("Feedback submission for recommendation: {}", request.recommendationId());

        FeedbackAcknowledgement response = feedbackService.submitFeedback(request, customerHash);

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Get profile snapshot (staff-facing).
     */
    @GetMapping("/profiles/{customerHash}")
    public ResponseEntity<RecommendationProfileView> getProfile(
            @PathVariable String customerHash,
            @RequestParam(defaultValue = "false") boolean includeHistory) {

        logger.info("Profile retrieval request for customer hash: {}", customerHash);

        RecommendationProfileView profile = profileService.getProfileView(
            customerHash, 
            includeHistory
        );

        if (profile == null) {
            return ResponseEntity.notFound().build();
        }

        return ResponseEntity.ok(profile);
    }

    /**
     * Exception handler for feedback/profile errors.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleException(Exception e) {
        logger.error("Error processing feedback/profile request", e);
        
        ErrorResponse error = new ErrorResponse(
            "FEEDBACK_ERROR",
            "Failed to process request",
            e.getMessage()
        );
        
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(error);
    }

    /**
     * Error response DTO.
     */
    record ErrorResponse(
        String type,
        String title,
        String detail
    ) {}
}
