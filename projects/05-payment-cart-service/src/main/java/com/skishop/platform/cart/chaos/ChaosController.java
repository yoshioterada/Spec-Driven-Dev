package com.skishop.platform.cart.chaos;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Chaos engineering control endpoint.
 * Only available in dev/test profiles.
 */
@RestController
@RequestMapping("/api/v1/chaos")
@Tag(name = "Chaos Engineering", description = "Control chaos testing scenarios (dev/test only)")
@Profile({"dev", "test"})
public class ChaosController {

    private final ChaosSimulator chaosSimulator;

    public ChaosController(ChaosSimulator chaosSimulator) {
        this.chaosSimulator = chaosSimulator;
    }

    @PostMapping("/enable")
    @Operation(summary = "Enable chaos engineering")
    public ResponseEntity<String> enable() {
        chaosSimulator.enable();
        return ResponseEntity.ok("Chaos engineering enabled");
    }

    @PostMapping("/disable")
    @Operation(summary = "Disable chaos engineering")
    public ResponseEntity<String> disable() {
        chaosSimulator.disable();
        return ResponseEntity.ok("Chaos engineering disabled");
    }

    @PostMapping("/scenario/{scenario}")
    @Operation(summary = "Set chaos scenario")
    public ResponseEntity<String> setScenario(@PathVariable String scenario) {
        try {
            ChaosSimulator.ChaosScenario chaosScenario = ChaosSimulator.ChaosScenario.valueOf(scenario.toUpperCase());
            chaosSimulator.setScenario(chaosScenario);
            return ResponseEntity.ok("Chaos scenario set to: " + chaosScenario);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body("Invalid scenario: " + scenario);
        }
    }

    @GetMapping("/scenarios")
    @Operation(summary = "List available chaos scenarios")
    public ResponseEntity<ChaosSimulator.ChaosScenario[]> listScenarios() {
        return ResponseEntity.ok(ChaosSimulator.ChaosScenario.values());
    }
}
