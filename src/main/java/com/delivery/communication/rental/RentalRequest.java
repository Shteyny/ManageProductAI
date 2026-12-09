package com.delivery.communication.rental;

public record RentalRequest(String id, long start, long end, double load, double volume,
                            String category, String location, int maxPickupMinutes) {
    public RentalRequest(String id, long start, long end, double load, double volume,
                         String category, String location) {
        this(id, start, end, load, volume, category, location, Integer.MAX_VALUE);
    }

    public RentalRequest {
        if (id == null || id.isBlank() || start < 0 || end <= start || end - start > 31536000000L
                || !Double.isFinite(load) || load <= 0 || !Double.isFinite(volume) || volume < 0 || maxPickupMinutes < 0) {
            throw new IllegalArgumentException("Invalid rental request");
        }
    }
}
