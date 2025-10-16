package com.skishop.platform.point.controller;

import com.skishop.platform.point.application.LedgerApplicationService;
import com.skishop.platform.point.domain.model.PointsJournal;
import com.skishop.platform.point.dto.AccrualRequest;
import com.skishop.platform.point.dto.LoyaltyBalanceDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/loyalty")
@Tag(name = "Loyalty", description = "Loyalty points management API")
public class LoyaltyQueryResource {

    private final LedgerApplicationService ledgerService;

    public LoyaltyQueryResource(LedgerApplicationService ledgerService) {
        this.ledgerService = ledgerService;
    }

    @GetMapping("/customers/{customerId}/balance")
    @Operation(summary = "Get customer loyalty balance", description = "Retrieves the current points balance and tier for a customer")
    public ResponseEntity<LoyaltyBalanceDto> getBalance(@PathVariable String customerId) {
        return ledgerService.getBalance(customerId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/customers/{customerId}/journal")
    @Operation(summary = "Get customer journal entries", description = "Retrieves paginated journal entries for a customer")
    public ResponseEntity<Page<PointsJournal>> getJournal(
            @PathVariable String customerId,
            Pageable pageable) {
        Page<PointsJournal> journal = ledgerService.getJournal(customerId, pageable);
        return ResponseEntity.ok(journal);
    }

    @PostMapping("/customers/{customerId}/accruals")
    @Operation(summary = "Accrue points (admin)", description = "Manually accrue points for a customer")
    public ResponseEntity<Void> accruePoints(
            @PathVariable String customerId,
            @Valid @RequestBody AccrualRequest request,
            @RequestHeader(value = "X-Performed-By", required = false, defaultValue = "system") String performedBy) {
        ledgerService.accruePoints(customerId, request, performedBy);
        return ResponseEntity.status(HttpStatus.ACCEPTED).build();
    }
}
