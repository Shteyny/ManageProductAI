package com.delivery.rental.services;

import com.delivery.communication.rental.*;
import com.delivery.rental.domain.RentalCar;
import java.util.*;

public final class RentalReservationService {
    private final RentalCar car;
    private final RentalPricingService pricing = new RentalPricingService();
    private final Map<String, RentalRequest> reservations = new HashMap<>();
    private final Set<String> closed = new HashSet<>();

    public RentalReservationService(RentalCar car) {
        this.car = car;
    }

    public RentalCar.Status status(long now) {
        if (reservations.values().stream().anyMatch(r -> r.start() <= now && now < r.end()))
            return RentalCar.Status.RENTED;
        if (reservations.values().stream().anyMatch(r -> now < r.start()))
            return RentalCar.Status.RESERVED;
        return car.status();
    }

    public RentalOffer quote(RentalRequest request) {
        if (closed.contains(request.id()) || car.status() != RentalCar.Status.AVAILABLE
                || request.start() < car.availableFrom() || request.end() > car.availableUntil()
                || car.pickupMinutes() > request.maxPickupMinutes()
                || request.load() > car.capacity() || request.volume() > car.volume()
                || request.category() != null && !request.category().equals(car.category())
                || request.location() != null && !request.location().equals(car.location())) return null;
        for (RentalRequest other : reservations.values()) {
            if (request.equals(other)) continue;
            if (request.id().equals(other.id())
                    || request.start() < other.end() && other.start() < request.end()) return null;
        }
        return new RentalOffer(request.id(), car.id(), car.capacity(), car.volume(), car.category(),
                car.location(), car.pickupMinutes(), pricing.quote(car, request.end() - request.start()), request.start(), request.end());
    }

    public synchronized RentalOffer reserve(RentalRequest request) {
        RentalOffer offer = quote(request);
        if (offer != null) reservations.put(request.id(), request);
        return offer;
    }

    public synchronized void release(String id) {
        closed.add(id);
        reservations.remove(id);
    }
}
