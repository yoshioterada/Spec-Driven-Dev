package com.skishop.platform.inventory.domain.exception;

import com.skishop.platform.inventory.domain.model.ReservationStatus;

public class ReservationStatusException extends RuntimeException {

    private final String reservationId;
    private final ReservationStatus status;

    public ReservationStatusException(String reservationId, ReservationStatus status, String message) {
        super(message);
        this.reservationId = reservationId;
        this.status = status;
    }

    public String getReservationId() {
        return reservationId;
    }

    public ReservationStatus getStatus() {
        return status;
    }
}
