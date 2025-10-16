package com.skishop.platform.inventory.api.dto;

import java.util.List;

public record ReplenishmentSuggestionPageResponse(
        List<ReplenishmentSuggestionResponse> data,
        long totalElements,
        int totalPages,
        int pageNumber,
        int pageSize) {}
