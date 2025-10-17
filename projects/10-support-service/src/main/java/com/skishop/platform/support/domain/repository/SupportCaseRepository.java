package com.skishop.platform.support.domain.repository;

import com.skishop.platform.support.domain.entity.SupportCase;
import com.skishop.platform.support.domain.valueobject.CaseStatus;
import com.skishop.platform.support.domain.valueobject.Severity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Repository interface for SupportCase aggregate.
 */
@Repository
public interface SupportCaseRepository extends JpaRepository<SupportCase, String> {

    /**
     * Find cases by status and severity with pagination.
     */
    Page<SupportCase> findByStatusAndSeverity(CaseStatus status, Severity severity, Pageable pageable);

    /**
     * Find cases by status.
     */
    Page<SupportCase> findByStatus(CaseStatus status, Pageable pageable);

    /**
     * Find cases by user hash.
     */
    Page<SupportCase> findByUserHash(String userHash, Pageable pageable);

    /**
     * Find cases by assignee hash.
     */
    Page<SupportCase> findByCurrentAssigneeHash(String assigneeHash, Pageable pageable);

    /**
     * Find case by order ID.
     */
    Optional<SupportCase> findByOrderId(String orderId);

    /**
     * Find case by shipment ID.
     */
    Optional<SupportCase> findByShipmentId(String shipmentId);

    /**
     * Find case by RMA ID.
     */
    Optional<SupportCase> findByRmaId(String rmaId);

    /**
     * Find cases with response due before a certain time.
     */
    List<SupportCase> findByResponseDueAtBeforeAndStatusIn(Instant before, List<CaseStatus> statuses);

    /**
     * Find cases with resolution due before a certain time.
     */
    List<SupportCase> findByResolutionDueAtBeforeAndStatusIn(Instant before, List<CaseStatus> statuses);
}
