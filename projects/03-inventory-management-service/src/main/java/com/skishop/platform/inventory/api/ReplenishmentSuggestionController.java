package com.skishop.platform.inventory.api;

import com.skishop.platform.inventory.api.dto.ReplenishmentSuggestionPageResponse;
import com.skishop.platform.inventory.api.dto.ReplenishmentSuggestionResponse;
import com.skishop.platform.inventory.application.ReplenishmentSuggestionService;
import com.skishop.platform.inventory.application.ReplenishmentSuggestionService.SuggestionQuery;
import com.skishop.platform.inventory.domain.model.ReplenishmentSuggestion;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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
public class ReplenishmentSuggestionController {

    private final ReplenishmentSuggestionService replenishmentSuggestionService;

    public ReplenishmentSuggestionController(ReplenishmentSuggestionService replenishmentSuggestionService) {
        this.replenishmentSuggestionService = replenishmentSuggestionService;
    }

    @Operation(summary = "List replenishment suggestions")
    @GetMapping("/replenishment-suggestions")
    public ResponseEntity<ReplenishmentSuggestionPageResponse> listSuggestions(
            @RequestParam(value = "warehouseId", required = false) String warehouseId,
            @RequestParam(value = "status", required = false) ReplenishmentSuggestion.Status status,
            @RequestParam(value = "page", defaultValue = "0") @Min(0) int page,
            @RequestParam(value = "size", defaultValue = "20") @Min(1) @Max(100) int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<ReplenishmentSuggestion> result = replenishmentSuggestionService.findSuggestions(
                new SuggestionQuery(warehouseId, status), pageable);
        return ResponseEntity.ok(new ReplenishmentSuggestionPageResponse(
                result.map(ReplenishmentSuggestionResponse::from).getContent(),
                result.getTotalElements(),
                result.getTotalPages(),
                result.getNumber(),
                result.getSize()));
    }
}
