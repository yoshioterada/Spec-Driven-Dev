package com.skishop.platform.coupon.controller;

import com.skishop.platform.coupon.application.CampaignApplicationService;
import com.skishop.platform.coupon.domain.CampaignStatus;
import com.skishop.platform.coupon.dto.CampaignDto;
import com.skishop.platform.coupon.dto.CreateCampaignRequest;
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
}
