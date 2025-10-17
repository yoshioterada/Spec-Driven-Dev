package com.skishop.platform.coupon.controller;

import com.skishop.platform.coupon.application.CampaignApplicationService;
import com.skishop.platform.coupon.domain.CampaignStatus;
import com.skishop.platform.coupon.dto.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/campaigns")
@Tag(name = "Campaign Administration", description = "Campaign lifecycle management APIs")
public class CampaignController {

    private final CampaignApplicationService campaignService;

    public CampaignController(CampaignApplicationService campaignService) {
        this.campaignService = campaignService;
    }

    @PostMapping
    @Operation(summary = "Create a new campaign", description = "Creates a new promotional campaign with rules and budget")
    public ResponseEntity<CampaignDto> createCampaign(@Valid @RequestBody CreateCampaignRequest request) {
        CampaignDto campaign = campaignService.createCampaign(request);
        return new ResponseEntity<>(campaign, HttpStatus.CREATED);
    }

    @GetMapping
    @Operation(summary = "List campaigns", description = "Lists all campaigns with optional status filter")
    public ResponseEntity<Page<CampaignDto>> listCampaigns(
            @RequestParam(required = false) CampaignStatus status,
            @PageableDefault(size = 20) Pageable pageable) {
        Page<CampaignDto> campaigns = campaignService.listCampaigns(status, pageable);
        return ResponseEntity.ok(campaigns);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get campaign details", description = "Retrieves detailed information about a specific campaign")
    public ResponseEntity<CampaignDto> getCampaign(@PathVariable String id) {
        CampaignDto campaign = campaignService.getCampaign(id);
        return ResponseEntity.ok(campaign);
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Update campaign", description = "Updates campaign attributes")
    public ResponseEntity<CampaignDto> updateCampaign(
            @PathVariable String id,
            @Valid @RequestBody UpdateCampaignRequest request) {
        CampaignDto campaign = campaignService.updateCampaign(id, request);
        return ResponseEntity.ok(campaign);
    }

    @PostMapping("/{id}/activate")
    @Operation(summary = "Activate campaign", description = "Activates a campaign making it available for coupon issuance")
    public ResponseEntity<Void> activateCampaign(@PathVariable String id) {
        campaignService.activateCampaign(id);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/{id}/deactivate")
    @Operation(summary = "Deactivate campaign", description = "Deactivates a campaign")
    public ResponseEntity<Void> deactivateCampaign(
            @PathVariable String id,
            @RequestParam(required = false) String reason) {
        campaignService.deactivateCampaign(id, reason);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/{id}/rules")
    @Operation(summary = "Publish rule version", description = "Publishes a new rule version for the campaign")
    public ResponseEntity<RuleVersionDto> publishRule(
            @PathVariable String id,
            @Valid @RequestBody PublishRuleRequest request) {
        RuleVersionDto ruleVersion = campaignService.publishRule(id, request);
        return new ResponseEntity<>(ruleVersion, HttpStatus.CREATED);
    }

    @GetMapping("/{id}/metrics")
    @Operation(summary = "Get campaign metrics", description = "Retrieves performance metrics for the campaign")
    public ResponseEntity<CampaignMetricsDto> getCampaignMetrics(
            @PathVariable String id,
            @RequestParam(required = false) String period) {
        CampaignMetricsDto metrics = campaignService.getCampaignMetrics(id, period);
        return ResponseEntity.ok(metrics);
    }
}
