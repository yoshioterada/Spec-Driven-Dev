package com.skishop.platform.inventory.api;

import com.skishop.platform.inventory.api.dto.SafetyStockUpdateRequest;
import com.skishop.platform.inventory.api.dto.StockAdjustmentRequest;
import com.skishop.platform.inventory.api.dto.StockAdjustmentResponse;
import com.skishop.platform.inventory.application.StockMaintenanceService;
import com.skishop.platform.inventory.application.StockMaintenanceService.AdjustStockCommand;
import com.skishop.platform.inventory.application.StockMaintenanceService.UpdateSafetyStockCommand;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/inventory", produces = MediaType.APPLICATION_JSON_VALUE)
@Validated
public class StockMaintenanceController {

    private static final String CORRELATION_HEADER = "X-Correlation-Id";

    private final StockMaintenanceService stockMaintenanceService;

    public StockMaintenanceController(StockMaintenanceService stockMaintenanceService) {
        this.stockMaintenanceService = stockMaintenanceService;
    }

    @Operation(summary = "Record a stock adjustment")
    @ApiResponses({@ApiResponse(responseCode = "201", description = "Adjustment recorded")})
    @PostMapping(path = "/stock-adjustments", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<StockAdjustmentResponse> adjustStock(
            @Valid @RequestBody StockAdjustmentRequest request,
            @RequestHeader(value = CORRELATION_HEADER, required = false) String correlationHeader) {
    AdjustStockCommand command = new AdjustStockCommand(
        request.sku(),
        request.warehouseId(),
        request.delta(),
        request.toAdjustmentType(),
        request.reason(),
        request.actorHash(),
        resolveCorrelationId(request.correlationId(), correlationHeader));
    var adjustment = stockMaintenanceService.adjustStock(command);
    return ResponseEntity.status(HttpStatus.CREATED)
        .location(URI.create("/api/v1/inventory/stock-adjustments/" + adjustment.id()))
        .body(StockAdjustmentResponse.from(adjustment));
    }

    @Operation(summary = "Update safety stock threshold for a SKU in a warehouse")
    @ApiResponses({@ApiResponse(responseCode = "204", description = "Safety stock updated")})
    @PutMapping(path = "/safety-stock/{sku}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> updateSafetyStock(
            @PathVariable("sku") String sku,
            @Valid @RequestBody SafetyStockUpdateRequest request,
            @RequestHeader(value = CORRELATION_HEADER, required = false) String correlationHeader) {
        UpdateSafetyStockCommand command = new UpdateSafetyStockCommand(
                sku,
                request.warehouseId(),
                request.safetyStock(),
                request.reason(),
                request.actorHash(),
                resolveCorrelationId(request.correlationId(), correlationHeader));
        stockMaintenanceService.updateSafetyStock(command);
        return ResponseEntity.noContent().build();
    }

    private String resolveCorrelationId(String requestValue, String headerValue) {
        return Optional.ofNullable(requestValue)
                .or(() -> Optional.ofNullable(headerValue))
                .orElse(null);
    }
}
