package com.skishop.platform.inventory.api;

import com.skishop.platform.inventory.api.dto.BundleAvailabilityResponse;
import com.skishop.platform.inventory.api.dto.BundleUpsertRequest;
import com.skishop.platform.inventory.application.BundleService;
import com.skishop.platform.inventory.application.BundleService.BundleUpsertCommand;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/inventory", produces = MediaType.APPLICATION_JSON_VALUE)
@Validated
public class BundleController {

    private final BundleService bundleService;

    public BundleController(BundleService bundleService) {
        this.bundleService = bundleService;
    }

    @Operation(summary = "Fetch bundle availability")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "Bundle availability returned")})
    @GetMapping("/bundles/{bundleSku}/availability")
    public ResponseEntity<BundleAvailabilityResponse> getBundleAvailability(
            @PathVariable("bundleSku") String bundleSku) {
        return ResponseEntity.ok(BundleAvailabilityResponse.from(bundleService.getAvailability(bundleSku)));
    }

    @Operation(summary = "Create or update bundle definition")
    @ApiResponses({@ApiResponse(responseCode = "201", description = "Bundle created")})
    @PostMapping(path = "/bundles", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> upsertBundle(@Valid @RequestBody BundleUpsertRequest request) {
        List<BundleUpsertCommand.Component> components = request.components().stream()
                .map(component -> new BundleUpsertCommand.Component(component.componentSku(), component.quantity()))
                .collect(Collectors.toList());
        boolean created = bundleService.upsertBundle(new BundleUpsertCommand(
                request.bundleSku(), request.displayName(), request.isActive(), components));
        URI location = URI.create("/api/v1/inventory/bundles/" + request.bundleSku() + "/availability");
        if (created) {
            return ResponseEntity.created(location).build();
        }
        return ResponseEntity.status(HttpStatus.OK).location(location).build();
    }

    @Operation(summary = "Deactivate a bundle")
    @ApiResponses({@ApiResponse(responseCode = "204", description = "Bundle deactivated")})
    @DeleteMapping("/bundles/{bundleSku}")
    public ResponseEntity<Void> deactivateBundle(@PathVariable("bundleSku") String bundleSku) {
        bundleService.deactivateBundle(bundleSku);
        return ResponseEntity.noContent().build();
    }
}
