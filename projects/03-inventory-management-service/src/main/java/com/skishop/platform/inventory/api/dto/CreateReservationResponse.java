package com.skishop.platform.inventory.api.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record CreateReservationResponse(
        @Schema(description = "Collection of reservation results created for the request")
                List<ReservationResponse> reservations) {}
