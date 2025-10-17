package com.skishop.platform.support.application.service;

import com.skishop.platform.support.domain.entity.SupportCase;
import com.skishop.platform.support.domain.repository.SupportCaseRepository;
import com.skishop.platform.support.domain.valueobject.CaseStatus;
import com.skishop.platform.support.domain.valueobject.Severity;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Query service for reading support case data.
 * Provides read-only operations optimized for querying.
 */
@Service
@Transactional(readOnly = true)
public class CaseQueryService {

    private final SupportCaseRepository caseRepository;

    public CaseQueryService(SupportCaseRepository caseRepository) {
        this.caseRepository = caseRepository;
    }

    /**
     * Get a case by ID with all related entities.
     */
    public SupportCase getCaseById(String caseId) {
        return caseRepository.findById(caseId)
            .orElseThrow(() -> new EntityNotFoundException("Case not found: " + caseId));
    }

    /**
     * List cases by status with pagination.
     */
    public Page<SupportCase> listCasesByStatus(CaseStatus status, Pageable pageable) {
        return caseRepository.findByStatus(status, pageable);
    }

    /**
     * List cases by status and severity with pagination.
     */
    public Page<SupportCase> listCasesByStatusAndSeverity(
        CaseStatus status,
        Severity severity,
        Pageable pageable
    ) {
        return caseRepository.findByStatusAndSeverity(status, severity, pageable);
    }

    /**
     * List cases for a specific user.
     */
    public Page<SupportCase> listCasesForUser(String userHash, Pageable pageable) {
        return caseRepository.findByUserHash(userHash, pageable);
    }

    /**
     * List cases assigned to a specific agent.
     */
    public Page<SupportCase> listCasesForAssignee(String assigneeHash, Pageable pageable) {
        return caseRepository.findByCurrentAssigneeHash(assigneeHash, pageable);
    }
}
