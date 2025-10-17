package com.skishop.platform.point.controller;

import com.skishop.platform.point.application.LedgerApplicationService;
import com.skishop.platform.point.application.TierApplicationService;
import com.skishop.platform.point.domain.model.PointsJournal;
import com.skishop.platform.point.domain.model.TierProgress;
import com.skishop.platform.point.dto.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/loyalty")
@Tag(name = "Loyalty", description = "Loyalty points management API")
@SecurityRequirement(name = "oauth2")
public class LoyaltyQueryResource {

    private final LedgerApplicationService ledgerService;
    private final TierApplicationService tierService;

    public LoyaltyQueryResource(LedgerApplicationService ledgerService, TierApplicationService tierService) {
        this.ledgerService = ledgerService;
        this.tierService = tierService;
    }

    @GetMapping("/customers/{customerId}/balance")
    @PreAuthorize("hasAuthority('SCOPE_loyalty.read')")
    @Operation(summary = "Get customer loyalty balance", description = "Retrieves the current points balance and tier for a customer")
    public ResponseEntity<LoyaltyBalanceDto> getBalance(
            @PathVariable String customerId,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId,
            @RequestHeader(value = "X-Trace-ID", required = false) String traceId) {
        
        // Set MDC for logging context
        if (correlationId != null) MDC.put("correlationId", correlationId);
        if (traceId != null) MDC.put("traceId", traceId);
        MDC.put("customerId", customerId);
        
        try {
            return ledgerService.getBalance(customerId)
                    .map(ResponseEntity::ok)
                    .orElse(ResponseEntity.notFound().build());
        } finally {
            MDC.clear();
        }
    }

    @GetMapping("/customers/{customerId}/journal")
    @PreAuthorize("hasAuthority('SCOPE_loyalty.read')")
    @Operation(summary = "Get customer journal entries", description = "Retrieves paginated journal entries for a customer")
    public ResponseEntity<Page<PointsJournal>> getJournal(
            @PathVariable String customerId,
            Pageable pageable) {
        Page<PointsJournal> journal = ledgerService.getJournal(customerId, pageable);
        return ResponseEntity.ok(journal);
    }

    @PostMapping("/customers/{customerId}/accruals")
    @PreAuthorize("hasAuthority('SCOPE_loyalty.write') and (hasRole('STAFF') or hasRole('ADMIN'))")
    @Operation(summary = "Accrue points (admin)", description = "Manually accrue points for a customer")
    public ResponseEntity<Void> accruePoints(
            @PathVariable String customerId,
            @Valid @RequestBody AccrualRequest request,
            @RequestHeader(value = "X-Performed-By", required = false, defaultValue = "system") String performedBy) {
        ledgerService.accruePoints(customerId, request, performedBy);
        return ResponseEntity.status(HttpStatus.ACCEPTED).build();
    }

    @PostMapping("/customers/{customerId}/redemptions")
    @PreAuthorize("hasAuthority('SCOPE_loyalty.write')")
    @Operation(summary = "Initiate point redemption", description = "Reserve points for redemption during checkout")
    public ResponseEntity<RedemptionTokenDto> startRedemption(
            @PathVariable String customerId,
            @Valid @RequestBody RedemptionRequest request) {
        RedemptionTokenDto token = ledgerService.reservePoints(customerId, request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(token);
    }

    @DeleteMapping("/redemptions/{reservationId}")
    @PreAuthorize("hasAuthority('SCOPE_loyalty.write')")
    @Operation(summary = "Cancel point redemption", description = "Release reserved points and cancel the redemption")
    public ResponseEntity<Void> cancelRedemption(
            @PathVariable String reservationId,
            @RequestParam(required = false, defaultValue = "User cancelled") String reason) {
        ledgerService.releaseReservation(reservationId, reason);
        return ResponseEntity.status(HttpStatus.ACCEPTED).build();
    }

    @GetMapping("/customers/{customerId}/tier")
    @PreAuthorize("hasAuthority('SCOPE_loyalty.read')")
    @Operation(summary = "Get customer tier information", description = "Retrieves tier progress and spend metrics")
    public ResponseEntity<TierProgressDto> getTierProgress(@PathVariable String customerId) {
        return tierService.getTierProgress(customerId)
                .map(progress -> new TierProgressDto(
                        progress.getCustomerId(),
                        progress.getCurrentTier(),
                        progress.getLifetimeSpend(),
                        progress.getAnnualSpend(),
                        progress.getPointsEarnedYtd(),
                        progress.getTierSince(),
                        progress.getLastTierEvaluation()
                ))
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/customers/{customerId}/tiers/evaluate")
    @PreAuthorize("hasAuthority('SCOPE_loyalty.write') and (hasRole('STAFF') or hasRole('ADMIN'))")
    @Operation(summary = "Force tier reevaluation", description = "Manually trigger tier evaluation for a customer")
    public ResponseEntity<Void> evaluateTier(@PathVariable String customerId) {
        tierService.evaluateTier(customerId);
        return ResponseEntity.status(HttpStatus.ACCEPTED).build();
    }

    @PostMapping("/customers/{customerId}/deductions")
    @PreAuthorize("hasAuthority('SCOPE_loyalty.write') and (hasRole('STAFF') or hasRole('ADMIN'))")
    @Operation(summary = "Deduct points (admin)", description = "Manually deduct points from a customer")
    public ResponseEntity<Void> deductPoints(
            @PathVariable String customerId,
            @Valid @RequestBody AccrualRequest request,
            @RequestHeader(value = "X-Performed-By", required = false, defaultValue = "system") String performedBy) {
        // Deduction is performed by passing negative points to accruePoints
        AccrualRequest deductionRequest = new AccrualRequest(
            -Math.abs(request.getPoints()),
            request.getReason(),
            request.getReferenceId()
        );
        ledgerService.accruePoints(customerId, deductionRequest, performedBy);
        return ResponseEntity.status(HttpStatus.ACCEPTED).build();
    }

    @GetMapping("/customers/{customerId}/expirations")
    @PreAuthorize("hasAuthority('SCOPE_loyalty.read')")
    @Operation(summary = "Get upcoming expirations", description = "Retrieves upcoming point expirations for a customer")
    public ResponseEntity<?> getExpirations(@PathVariable String customerId) {
        // This will be fully implemented when expiration tracking is enhanced
        return ResponseEntity.ok(java.util.List.of());
    }

    @GetMapping("/reservations/{reservationId}")
    @PreAuthorize("hasAuthority('SCOPE_loyalty.read')")
    @Operation(summary = "Get reservation status", description = "Retrieves details of a specific reservation")
    public ResponseEntity<RedemptionTokenDto> getReservation(@PathVariable String reservationId) {
        return ledgerService.getReservation(reservationId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
}
