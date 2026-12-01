package com.delivery.dto.scheduling;

import java.util.List;

public record VehicleOffer(String vehicleId, boolean available, double remainingCapacity,
                           List<TimeSlot> occupied) {
    public VehicleOffer {
        if (vehicleId == null || vehicleId.isBlank() || !Double.isFinite(remainingCapacity) || remainingCapacity < 0) {
            throw new IllegalArgumentException("Некорректное предложение автомобиля.");
        }
        occupied = List.copyOf(occupied);
    }
}
