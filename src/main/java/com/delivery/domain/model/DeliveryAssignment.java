package com.delivery.domain.model;

/** Интервал разгрузки в минутах от начала суток, границы [start, end). */
public record DeliveryAssignment(String reservationId, String orderId, String storeId,
                                 String vehicleId, String timeWindowId, int quantity,
                                 int startMinute, int endMinute) {
    public DeliveryAssignment {
        if (reservationId == null || reservationId.isBlank() || orderId == null || orderId.isBlank()
                || storeId == null || storeId.isBlank() || vehicleId == null || vehicleId.isBlank()
                || timeWindowId == null || timeWindowId.isBlank() || quantity <= 0
                || startMinute < 0 || endMinute > 1440 || startMinute >= endMinute) {
            throw new IllegalArgumentException("Некорректное назначение доставки.");
        }
    }
}
