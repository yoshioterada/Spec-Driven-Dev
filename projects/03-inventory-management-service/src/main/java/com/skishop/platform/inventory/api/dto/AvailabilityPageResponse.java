package com.skishop.platform.inventory.api.dto;

import java.util.List;

public record AvailabilityPageResponse(
        List<AvailabilityEntryResponse> data,
        long totalElements,
        int totalPages,
        int pageNumber,
        int pageSize) {}
