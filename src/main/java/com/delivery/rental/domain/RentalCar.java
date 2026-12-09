package com.delivery.rental.domain;

import java.math.BigDecimal;

public record RentalCar(String id, String model, String category, double capacity, double volume,
                        BigDecimal hourly, BigDecimal daily, int minimumHours, String location, int pickupMinutes,
                        Status status, long availableFrom, long availableUntil) {
    public enum Status { AVAILABLE, RESERVED, RENTED, MAINTENANCE, UNAVAILABLE }

    public RentalCar {
        if (id == null || !id.matches("[A-Za-z0-9_-]+") || model == null || category == null
                || location == null || status == null || !(capacity > 0) || !(volume > 0)
                || hourly.signum() < 0 || daily.signum() < 0 || minimumHours < 1
                || pickupMinutes < 0 || availableFrom >= availableUntil) throw new IllegalArgumentException("Invalid car " + id);
    }
}
