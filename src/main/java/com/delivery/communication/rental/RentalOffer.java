package com.delivery.communication.rental;

import java.math.BigDecimal;

public record RentalOffer(String contractId, String vehicleId, double capacity, double volume,
                          String category, String location, int pickupMinutes, BigDecimal price, long start, long end) {}
