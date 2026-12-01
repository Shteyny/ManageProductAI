package com.delivery.dto.scheduling;

import java.util.List;

public record VehicleOffer(String vehicleId, boolean available, double remainingCapacity,
                           List<TimeSlot> occupied, List<com.delivery.domain.model.DeliveryAssignment> assignments) {
    public VehicleOffer(String id, boolean available, double capacity, List<TimeSlot> occupied) {
        this(id, available, capacity, occupied, List.of());
    }
    public VehicleOffer {
        if (vehicleId == null || vehicleId.isBlank() || !Double.isFinite(remainingCapacity) || remainingCapacity < 0) {
            throw new IllegalArgumentException("Некорректное предложение автомобиля.");
        }
        occupied = List.copyOf(occupied);
        assignments = assignments == null ? List.of() : List.copyOf(assignments);
    }
}
