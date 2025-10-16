package com.skishop.platform.inventory.api;

import com.skishop.platform.inventory.api.dto.StockSummaryResponse;
import com.skishop.platform.inventory.application.StockQueryService;
import com.skishop.platform.inventory.domain.model.StockSummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/inventory", produces = MediaType.APPLICATION_JSON_VALUE)
@Validated
public class StockQueryController {

    private final StockQueryService stockQueryService;

    public StockQueryController(StockQueryService stockQueryService) {
        this.stockQueryService = stockQueryService;
    }

    @Operation(summary = "Fetch stock summary for a SKU across warehouses")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Stock summary found"),
        @ApiResponse(
                responseCode = "404",
                description = "Stock not found",
                content = @Content(schema = @Schema(implementation = org.springframework.http.ProblemDetail.class)))
    })
    @GetMapping("/stock-items/{sku}")
    public ResponseEntity<StockSummaryResponse> getStockSummary(@PathVariable("sku") String sku) {
        StockSummary summary = stockQueryService.getStockSummary(sku);
        return ResponseEntity.ok(StockSummaryResponse.fromDomain(summary));
    }
}
