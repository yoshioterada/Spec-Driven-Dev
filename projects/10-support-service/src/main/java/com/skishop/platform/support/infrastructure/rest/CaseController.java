package com.skishop.platform.support.infrastructure.rest;

import com.skishop.platform.support.application.command.*;
import com.skishop.platform.support.application.ai.CaseAIService;
import com.skishop.platform.support.application.dto.AttachmentUploadResponse;
import com.skishop.platform.support.application.dto.CaseResponse;
import com.skishop.platform.support.application.service.AttachmentService;
import com.skishop.platform.support.application.service.CaseApplicationService;
import com.skishop.platform.support.application.service.CaseQueryService;
import com.skishop.platform.support.domain.entity.SupportCase;
import com.skishop.platform.support.domain.valueobject.CaseStatus;
import com.skishop.platform.support.domain.valueobject.Severity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * REST controller for support case management operations.
 * Provides endpoints for creating, updating, querying, and managing support cases.
 */
@RestController
@RequestMapping("/api/v1/support/cases")
@Tag(name = "Support Cases", description = "Support case management API")
public class CaseController {

    private final CaseApplicationService applicationService;
    private final CaseQueryService queryService;
    private final AttachmentService attachmentService;
    private final CaseAIService aiService;

    public CaseController(
        CaseApplicationService applicationService,
        CaseQueryService queryService,
        AttachmentService attachmentService,
        CaseAIService aiService
    ) {
        this.applicationService = applicationService;
        this.queryService = queryService;
        this.attachmentService = attachmentService;
        this.aiService = aiService;
    }

    /**
     * Create a new support case.
     */
    @PostMapping
    @Operation(summary = "Create a new support case", description = "Creates a new support case with SLA timers and publishes CaseOpened event")
    public ResponseEntity<CaseResponse> createCase(
        @Valid @RequestBody CreateCaseRequest request,
        @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey
    ) {
        CreateCaseCommand command = new CreateCaseCommand(
            request.userHash(),
            request.category(),
            request.severity(),
            request.summary(),
            request.description(),
            request.orderId(),
            request.shipmentId(),
            request.rmaId()
        );

        SupportCase supportCase = applicationService.createCase(command);
        CaseResponse response = CaseResponse.from(supportCase);

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Get a support case by ID.
     */
    @GetMapping("/{caseId}")
    @Operation(summary = "Get case by ID", description = "Retrieves a support case with all notes and attachments")
    public ResponseEntity<CaseResponse> getCase(
        @Parameter(description = "Case ID") @PathVariable String caseId
    ) {
        SupportCase supportCase = queryService.getCaseById(caseId);
        CaseResponse response = CaseResponse.from(supportCase);

        return ResponseEntity.ok(response);
    }

    /**
     * List support cases with filters and pagination.
     */
    @GetMapping
    @Operation(summary = "List support cases", description = "Lists support cases with optional filters")
    public ResponseEntity<Page<CaseResponse>> listCases(
        @Parameter(description = "Filter by status") @RequestParam(required = false) CaseStatus status,
        @Parameter(description = "Filter by severity") @RequestParam(required = false) Severity severity,
        @Parameter(description = "Filter by user hash") @RequestParam(required = false) String userHash,
        @Parameter(description = "Filter by assignee hash") @RequestParam(required = false) String assigneeHash,
        @Parameter(description = "Page number (0-based)") @RequestParam(defaultValue = "0") int page,
        @Parameter(description = "Page size") @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "openedAt"));

        Page<SupportCase> cases;

        if (userHash != null) {
            cases = queryService.listCasesForUser(userHash, pageable);
        } else if (assigneeHash != null) {
            cases = queryService.listCasesForAssignee(assigneeHash, pageable);
        } else if (status != null && severity != null) {
            cases = queryService.listCasesByStatusAndSeverity(status, severity, pageable);
        } else if (status != null) {
            cases = queryService.listCasesByStatus(status, pageable);
        } else {
            // Default: list all open cases
            cases = queryService.listCasesByStatus(CaseStatus.OPEN, pageable);
        }

        Page<CaseResponse> response = cases.map(CaseResponse::summary);

        return ResponseEntity.ok(response);
    }

    /**
     * Add a note to a support case.
     */
    @PostMapping("/{caseId}/notes")
    @Operation(summary = "Add note to case", description = "Adds a new note to an existing support case")
    public ResponseEntity<CaseResponse> addNote(
        @Parameter(description = "Case ID") @PathVariable String caseId,
        @Valid @RequestBody AddNoteRequest request,
        @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey
    ) {
        AddNoteCommand command = new AddNoteCommand(
            caseId,
            request.authorHash(),
            request.visibility(),
            request.content()
        );

        SupportCase supportCase = applicationService.addNote(command);
        CaseResponse response = CaseResponse.from(supportCase);

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Assign a support case to an agent.
     */
    @PostMapping("/{caseId}:assign")
    @Operation(summary = "Assign case", description = "Assigns a support case to an agent")
    public ResponseEntity<CaseResponse> assignCase(
        @Parameter(description = "Case ID") @PathVariable String caseId,
        @Parameter(description = "Assignee hash") @RequestParam String assigneeHash
    ) {
        AssignCaseCommand command = new AssignCaseCommand(caseId, assigneeHash);

        SupportCase supportCase = applicationService.assignCase(command);
        CaseResponse response = CaseResponse.from(supportCase);

        return ResponseEntity.ok(response);
    }

    /**
     * Escalate a support case to the next tier.
     */
    @PostMapping("/{caseId}:escalate")
    @Operation(summary = "Escalate case", description = "Escalates a support case to the next tier")
    public ResponseEntity<CaseResponse> escalateCase(
        @Parameter(description = "Case ID") @PathVariable String caseId,
        @Parameter(description = "Escalation reason") @RequestParam(required = false) String reason
    ) {
        EscalateCaseCommand command = new EscalateCaseCommand(caseId, reason);

        SupportCase supportCase = applicationService.escalateCase(command);
        CaseResponse response = CaseResponse.from(supportCase);

        return ResponseEntity.accepted().body(response);
    }

    /**
     * Close a support case.
     */
    @PostMapping("/{caseId}:close")
    @Operation(summary = "Close case", description = "Closes a support case with resolution details")
    public ResponseEntity<CaseResponse> closeCase(
        @Parameter(description = "Case ID") @PathVariable String caseId,
        @Parameter(description = "Resolution code") @RequestParam String resolutionCode,
        @Parameter(description = "Resolution summary") @RequestParam(required = false) String resolutionSummary
    ) {
        CloseCaseCommand command = new CloseCaseCommand(caseId, resolutionCode, resolutionSummary);

        SupportCase supportCase = applicationService.closeCase(command);
        CaseResponse response = CaseResponse.from(supportCase);

        return ResponseEntity.accepted().body(response);
    }

    /**
     * Update case properties (category, severity).
     */
    @PatchMapping("/{caseId}")
    @Operation(summary = "Update case", description = "Updates case properties like category or severity")
    public ResponseEntity<CaseResponse> updateCase(
        @Parameter(description = "Case ID") @PathVariable String caseId,
        @Parameter(description = "New category") @RequestParam(required = false) String category,
        @Parameter(description = "New severity") @RequestParam(required = false) Severity severity
    ) {
        UpdateCaseCommand command = new UpdateCaseCommand(caseId, category, severity);

        SupportCase supportCase = applicationService.updateCase(command);
        CaseResponse response = CaseResponse.from(supportCase);

        return ResponseEntity.ok(response);
    }

    /**
     * Prepare attachment upload by generating pre-signed URL.
     */
    @PostMapping("/{caseId}/attachments:prepare")
    @Operation(summary = "Prepare attachment upload", description = "Generates a pre-signed URL for uploading attachments")
    public ResponseEntity<AttachmentUploadResponse> prepareAttachmentUpload(
        @Parameter(description = "Case ID") @PathVariable String caseId,
        @Parameter(description = "File name") @RequestParam String fileName,
        @Parameter(description = "Content type") @RequestParam String contentType,
        @Parameter(description = "File size in bytes") @RequestParam Long sizeBytes
    ) {
        PrepareAttachmentCommand command = new PrepareAttachmentCommand(
            caseId,
            fileName,
            contentType,
            sizeBytes
        );

        AttachmentUploadResponse response = attachmentService.prepareAttachmentUpload(command);

        return ResponseEntity.ok(response);
    }

    /**
     * Snooze SLA timers for a case.
     */
    @PostMapping("/{caseId}:snooze")
    @Operation(summary = "Snooze case SLA", description = "Snooze SLA timers when waiting for external dependency")
    public ResponseEntity<CaseResponse> snoozeCase(
        @Parameter(description = "Case ID") @PathVariable String caseId,
        @Valid @RequestBody SnoozeCaseRequest request
    ) {
        SnoozeCaseCommand command = new SnoozeCaseCommand(
            caseId,
            request.snoozeReason(),
            request.snoozeUntil()
        );

        SupportCase supportCase = applicationService.snoozeCase(command);
        CaseResponse response = CaseResponse.from(supportCase);

        return ResponseEntity.accepted().body(response);
    }

    /**
     * Resume snoozed SLA timers for a case.
     */
    @PostMapping("/{caseId}:resume")
    @Operation(summary = "Resume case SLA", description = "Resume snoozed SLA timers")
    public ResponseEntity<CaseResponse> resumeCase(
        @Parameter(description = "Case ID") @PathVariable String caseId
    ) {
        ResumeCaseCommand command = new ResumeCaseCommand(caseId);

        SupportCase supportCase = applicationService.resumeCase(command);
        CaseResponse response = CaseResponse.from(supportCase);

        return ResponseEntity.accepted().body(response);
    }

    /**
     * Internal scheduler tick handler for SLA breach detection.
     */
    @PostMapping("/slas:tick")
    @Operation(summary = "SLA scheduler tick", description = "Internal endpoint for SLA scheduler batch processing")
    public ResponseEntity<Void> processSLATick(
        @Valid @RequestBody SLATickRequest request
    ) {
        SLATickCommand command = new SLATickCommand(
            request.timerBatchId(),
            request.timerIds()
        );

        applicationService.processSLATick(command);

        return ResponseEntity.noContent().build();
    }

    /**
     * Trigger AI-powered classification for a case.
     * POST method as per specification Section 6.3.
     */
    @PostMapping("/{caseId}:ai-classify")
    @Operation(summary = "AI case classification", description = "Trigger AI-powered classification for a case")
    public ResponseEntity<CaseAIService.CaseClassification> classifyCase(
        @Parameter(description = "Case ID") @PathVariable String caseId
    ) {
        CaseAIService.CaseClassification classification = aiService.classifyCase(caseId);
        return ResponseEntity.accepted().body(classification);
    }

    /**
     * Generate AI-powered summary for a case.
     * POST method as per specification Section 6.3.
     */
    @PostMapping("/{caseId}:ai-summarize")
    @Operation(summary = "AI case summary", description = "Generate AI-powered summary for a case")
    public ResponseEntity<String> summarizeCase(
        @Parameter(description = "Case ID") @PathVariable String caseId
    ) {
        String summary = aiService.summarizeCase(caseId);
        return ResponseEntity.accepted().body(summary);
    }

    /**
     * Get AI-powered response suggestion for a case.
     * POST method as per specification Section 6.3.
     */
    @PostMapping("/{caseId}:ai-reply")
    @Operation(summary = "AI response suggestion", description = "Get AI-powered response suggestion for a case")
    public ResponseEntity<String> suggestResponse(
        @Parameter(description = "Case ID") @PathVariable String caseId
    ) {
        String suggestion = aiService.suggestResponse(caseId);
        if (suggestion == null) {
            return ResponseEntity.noContent().build();
        }
        return ResponseEntity.ok(suggestion);
    }
}
