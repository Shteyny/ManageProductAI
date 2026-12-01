package com.delivery.dto.scheduling;

public record ReservationKey(String reservationId) {
    public ReservationKey {
        if (reservationId == null || reservationId.isBlank()) {
            throw new IllegalArgumentException("Не указан идентификатор резервирования.");
        }
    }
}
