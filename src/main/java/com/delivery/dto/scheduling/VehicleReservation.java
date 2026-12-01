package com.delivery.dto.scheduling;
import com.delivery.domain.model.DeliveryAssignment;
public record VehicleReservation(DeliveryAssignment assignment, double averageSpeedKmh) {
    public VehicleReservation {
        if (assignment == null || !Double.isFinite(averageSpeedKmh) || averageSpeedKmh <= 0) throw new IllegalArgumentException("Некорректные параметры резервирования автомобиля.");
    }
}
