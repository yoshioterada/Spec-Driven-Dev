package com.skishop.platform.inventory.api;

import com.skishop.platform.inventory.api.dto.AvailabilityEntryResponse;
import com.skishop.platform.inventory.api.dto.AvailabilityPageResponse;
import com.skishop.platform.inventory.application.AvailabilityQuery;
import com.skishop.platform.inventory.application.StockQueryService;
import com.skishop.platform.inventory.domain.model.AvailabilityView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/inventory", produces = MediaType.APPLICATION_JSON_VALUE)
@Validated
public class AvailabilityQueryController {

    private static final int MAX_PAGE_SIZE = 100;

    private final StockQueryService stockQueryService;

    public AvailabilityQueryController(StockQueryService stockQueryService) {
        this.stockQueryService = stockQueryService;
    }

    @Operation(summary = "Search inventory availability across warehouses and channels")
    @GetMapping("/availability")
    public ResponseEntity<AvailabilityPageResponse> getAvailability(
            @Parameter(description = "Filter by SKU", in = ParameterIn.QUERY)
                    @RequestParam(name = "sku", required = false)
                    String sku,
            @Parameter(description = "Filter by warehouse", in = ParameterIn.QUERY)
                    @RequestParam(name = "warehouseId", required = false)
                    String warehouseId,
            @Parameter(description = "Filter by channel", in = ParameterIn.QUERY)
                    @RequestParam(name = "channel", required = false)
                    String channel,
            @Parameter(
                            name = "page",
                            description = "Page number (0 indexed)",
                            schema = @Schema(type = "integer", defaultValue = "0", minimum = "0"),
                            in = ParameterIn.QUERY)
                    @RequestParam(name = "page", defaultValue = "0")
                    @Min(0)
                    int page,
            @Parameter(
                            name = "size",
                            description = "Page size (max 100)",
                            schema = @Schema(type = "integer", defaultValue = "20", minimum = "1", maximum = "100"),
                            in = ParameterIn.QUERY)
                    @RequestParam(name = "size", defaultValue = "20")
                    @Min(1)
                    @Max(MAX_PAGE_SIZE)
                    int size) {
        Pageable pageable = PageRequest.of(page, Math.min(size, MAX_PAGE_SIZE), Sort.by("sku").ascending());
        AvailabilityQuery query = new AvailabilityQuery(
                Optional.ofNullable(sku), Optional.ofNullable(warehouseId), Optional.ofNullable(channel));
        Page<AvailabilityView> availabilityPage = stockQueryService.findAvailability(query, pageable);

        List<AvailabilityEntryResponse> entries = availabilityPage.getContent().stream()
                .map(AvailabilityEntryResponse::fromDomain)
                .toList();

        AvailabilityPageResponse response = new AvailabilityPageResponse(
                entries,
                availabilityPage.getTotalElements(),
                availabilityPage.getTotalPages(),
                availabilityPage.getNumber(),
                availabilityPage.getSize());

        return ResponseEntity.ok(response);
    }
}
