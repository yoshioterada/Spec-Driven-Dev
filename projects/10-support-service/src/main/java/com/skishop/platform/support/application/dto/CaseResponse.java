package com.skishop.platform.support.application.dto;

import com.skishop.platform.support.domain.entity.SupportCase;
import com.skishop.platform.support.domain.valueobject.CaseStatus;
import com.skishop.platform.support.domain.valueobject.Severity;

import java.time.Instant;
import java.util.List;

/**
 * DTO for Support Case response.
 */
public record CaseResponse(
    String caseId,
    String userHash,
    String category,
    Severity severity,
    CaseStatus status,
    String summary,
    String description,
    Instant openedAt,
    Instant closedAt,
    Instant responseDueAt,
    Instant resolutionDueAt,
    String currentAssigneeHash,
    Integer escalationLevel,
    String orderId,
    String shipmentId,
    String rmaId,
    Long version,
    List<NoteResponse> notes,
    List<AttachmentResponse> attachments
) {
    /**
     * Create a CaseResponse from a SupportCase entity.
     */
    public static CaseResponse from(SupportCase supportCase) {
        return new CaseResponse(
            supportCase.getCaseId(),
            supportCase.getUserHash(),
            supportCase.getCategory(),
            supportCase.getSeverity(),
            supportCase.getStatus(),
            supportCase.getSummary(),
            supportCase.getDescription(),
            supportCase.getOpenedAt(),
            supportCase.getClosedAt(),
            supportCase.getResponseDueAt(),
            supportCase.getResolutionDueAt(),
            supportCase.getCurrentAssigneeHash(),
            supportCase.getEscalationLevel(),
            supportCase.getOrderId(),
            supportCase.getShipmentId(),
            supportCase.getRmaId(),
            supportCase.getVersion(),
            supportCase.getNotes().stream().map(NoteResponse::from).toList(),
            supportCase.getAttachments().stream().map(AttachmentResponse::from).toList()
        );
    }

    /**
     * Create a summary CaseResponse (without notes and attachments for list views).
     */
    public static CaseResponse summary(SupportCase supportCase) {
        return new CaseResponse(
            supportCase.getCaseId(),
            supportCase.getUserHash(),
            supportCase.getCategory(),
            supportCase.getSeverity(),
            supportCase.getStatus(),
            supportCase.getSummary(),
            supportCase.getDescription(),
            supportCase.getOpenedAt(),
            supportCase.getClosedAt(),
            supportCase.getResponseDueAt(),
            supportCase.getResolutionDueAt(),
            supportCase.getCurrentAssigneeHash(),
            supportCase.getEscalationLevel(),
            supportCase.getOrderId(),
            supportCase.getShipmentId(),
            supportCase.getRmaId(),
            supportCase.getVersion(),
            null,
            null
        );
    }
}
