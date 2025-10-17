package com.skishop.platform.delivery.domain.entity;

import com.skishop.platform.delivery.domain.enums.CompensationType;
import com.skishop.platform.delivery.domain.enums.ExceptionSeverity;
import com.skishop.platform.delivery.domain.enums.ExceptionType;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Shipment exception entity tracking delivery issues, classification, and compensation.
 */
@Entity
@Table(name = "shipment_exception", indexes = {
    @Index(name = "idx_shipment_exception_shipment_id", columnList = "shipment_id"),
    @Index(name = "idx_shipment_exception_type", columnList = "exception_type"),
    @Index(name = "idx_shipment_exception_severity", columnList = "severity"),
    @Index(name = "idx_shipment_exception_status", columnList = "status")
})
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ShipmentException {

    @Id
    @Column(name = "id", length = 26, nullable = false)
    private String id; // ULID

    @Column(name = "shipment_id", length = 26, nullable = false)
    private String shipmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "exception_type", nullable = false, length = 50)
    private ExceptionType exceptionType;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 20)
    private ExceptionSeverity severity;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "compensation_type", length = 30)
    private CompensationType compensationType;

    @Column(name = "compensation_amount", precision = 10, scale = 2)
    private BigDecimal compensationAmount;

    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private String status = "OPEN"; // OPEN, RESOLVED, ESCALATED

    @Column(name = "resolution_notes", columnDefinition = "TEXT")
    private String resolutionNotes;

    @Column(name = "support_case_id", length = 26)
    private String supportCaseId;

    @Column(name = "metadata", columnDefinition = "jsonb")
    @JdbcTypeCode(SqlTypes.JSON)
    private String metadata;

    @Column(name = "raised_at", nullable = false)
    private Instant raisedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Version
    @Column(name = "version")
    private Long version;
}
