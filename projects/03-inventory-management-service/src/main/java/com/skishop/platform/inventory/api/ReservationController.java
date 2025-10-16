package com.skishop.platform.inventory.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skishop.platform.inventory.api.dto.ConfirmReservationRequest;
import com.skishop.platform.inventory.api.dto.CreateReservationRequest;
import com.skishop.platform.inventory.api.dto.CreateReservationResponse;
import com.skishop.platform.inventory.api.dto.ReleaseReservationRequest;
import com.skishop.platform.inventory.api.dto.ReservationResponse;
import com.skishop.platform.inventory.application.ReservationApplicationService;
import com.skishop.platform.inventory.application.ReservationApplicationService.ConfirmReservationCommand;
import com.skishop.platform.inventory.application.ReservationApplicationService.CreateReservationCommand;
import com.skishop.platform.inventory.application.ReservationApplicationService.ReleaseReservationCommand;
import com.skishop.platform.inventory.domain.exception.IdempotencyConflictException;
import com.skishop.platform.inventory.support.RedisIdempotencyService;
import com.skishop.platform.inventory.support.RedisIdempotencyService.StoredIdempotencyRecord;
import com.skishop.platform.inventory.support.RequireIdempotency;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(path = "/api/v1/inventory", produces = MediaType.APPLICATION_JSON_VALUE)
@Validated
public class ReservationController {

    private static final String CORRELATION_HEADER = "X-Correlation-Id";

    private final ReservationApplicationService reservationApplicationService;
    private final RedisIdempotencyService idempotencyService;
    private final ObjectMapper objectMapper;

    public ReservationController(
            ReservationApplicationService reservationApplicationService,
            RedisIdempotencyService idempotencyService,
            ObjectMapper objectMapper) {
        this.reservationApplicationService = reservationApplicationService;
        this.idempotencyService = idempotencyService;
        this.objectMapper = objectMapper;
    }

    @Operation(summary = "Create inventory reservations for an order")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Reservations created"),
        @ApiResponse(
                responseCode = "409",
                description = "Idempotency conflict",
                content = @Content(schema = @Schema(implementation = org.springframework.http.ProblemDetail.class)))
    })
    @PostMapping(path = "/reservations", consumes = MediaType.APPLICATION_JSON_VALUE)
    @RequireIdempotency
    public ResponseEntity<CreateReservationResponse> createReservations(
            @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody CreateReservationRequest request) {
        String requestHash = idempotencyService.hashRequest(request);
        Optional<StoredIdempotencyRecord> existingRecord = idempotencyService.find(idempotencyKey);
        if (existingRecord.isPresent()) {
            StoredIdempotencyRecord record = existingRecord.get();
            if (!record.requestHash().equals(requestHash)) {
                throw new IdempotencyConflictException(idempotencyKey);
            }
            return ResponseEntity.status(record.statusCode()).body(readCachedResponse(record.payload()));
        }

        CreateReservationCommand command = new CreateReservationCommand(
                request.orderId(),
                request.lines().stream()
                        .map(line -> new CreateReservationCommand.Line(line.sku(), line.warehouseId(), line.quantity()))
                        .collect(Collectors.toList()),
                request.ttlSeconds(),
                Optional.ofNullable(request.correlationId()).orElse(request.orderId()),
                request.actorHash(),
                idempotencyKey);
        List<ReservationResponse> reservations = reservationApplicationService.createReservations(command).stream()
                .map(ReservationResponse::fromResult)
                .toList();
        CreateReservationResponse response = new CreateReservationResponse(reservations);
        idempotencyService.store(idempotencyKey, requestHash, response, HttpStatus.CREATED.value());
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @Operation(summary = "Confirm a reservation")
    @PatchMapping(path = "/reservations/{reservationId}/confirm", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ReservationResponse> confirmReservation(
            @PathVariable("reservationId") String reservationId,
            @Valid @RequestBody(required = false) ConfirmReservationRequest request,
            @RequestHeader(value = CORRELATION_HEADER, required = false) String correlationHeader) {
        ConfirmReservationCommand command = new ConfirmReservationCommand(
                reservationId,
                request != null ? request.quantity() : null,
                resolveCorrelationId(request != null ? request.correlationId() : null, correlationHeader),
                request != null ? request.actorHash() : null,
                request != null ? request.reason() : null);
        return ResponseEntity.ok(ReservationResponse.fromResult(reservationApplicationService.confirmReservation(command)));
    }

    @Operation(summary = "Release a reservation")
    @PatchMapping(path = "/reservations/{reservationId}/release", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ReservationResponse> releaseReservation(
            @PathVariable("reservationId") String reservationId,
            @Valid @RequestBody ReleaseReservationRequest request,
            @RequestHeader(value = CORRELATION_HEADER, required = false) String correlationHeader) {
        ReleaseReservationCommand command = new ReleaseReservationCommand(
                reservationId,
                request.quantity(),
                resolveCorrelationId(request.correlationId(), correlationHeader),
                request.actorHash(),
                request.reason());
        return ResponseEntity.ok(ReservationResponse.fromResult(reservationApplicationService.releaseReservation(command)));
    }

    @Operation(summary = "Fetch reservation details")
    @ApiResponses({@ApiResponse(responseCode = "200", description = "Reservation found")})
    @GetMapping("/reservations/{reservationId}")
    public ResponseEntity<ReservationResponse> getReservation(
            @Parameter(in = ParameterIn.PATH, description = "Reservation identifier")
                    @PathVariable("reservationId")
                    String reservationId) {
        return ResponseEntity.ok(
                ReservationResponse.fromResult(reservationApplicationService.getReservation(reservationId)));
    }

    private CreateReservationResponse readCachedResponse(String payload) {
        try {
            return objectMapper.readValue(payload, CreateReservationResponse.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize cached idempotent response", e);
        }
    }

    private String resolveCorrelationId(String requestValue, String headerValue) {
        return Optional.ofNullable(requestValue)
                .or(() -> Optional.ofNullable(headerValue))
                .orElse(null);
    }
}
