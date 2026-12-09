package com.delivery.services.cost;

import com.delivery.domain.model.*;
import com.delivery.dto.InitializationData;
import java.math.*;
import java.util.*;

public final class DeliveryCostService {
    public record Cost(BigDecimal own, BigDecimal rental, int ownedCars, int rentedCars) {
        public BigDecimal total() { return own.add(rental); }
        public int count() { return ownedCars + rentedCars; }
        public BigDecimal saving(Cost after) { return total().subtract(after.total()); }
        public String percent(Cost after) {
            if (total().signum() == 0) return "—";
            return saving(after).movePointRight(2).divide(total(), 2, RoundingMode.HALF_UP) + "%";
        }
    }

    public Cost calculate(DeliveryPlan plan, InitializationData data) {
        Map<String, Store> stores = new HashMap<>();
        Map<String, Vehicle> fleet = new HashMap<>();
        if (data != null && data.getStores() != null) data.getStores().forEach(s -> stores.put(s.getId(), s));
        if (data != null && data.getVehicles() != null) data.getVehicles().forEach(v -> fleet.put(v.getId(), v));
        Set<String> own = new HashSet<>();
        Set<String> contracts = new HashSet<>();
        BigDecimal transport = BigDecimal.ZERO;
        BigDecimal rental = BigDecimal.ZERO;
        for (Route route : plan.getRoutes()) {
            if (route.getAssignments().isEmpty()) continue;
            Vehicle vehicle = fleet.get(route.getVehicleId());
            if (vehicle != null && vehicle.rental != null) {
                if (contracts.add(vehicle.rental.contractId())) rental = rental.add(vehicle.rental.price());
                continue;
            }
            own.add(route.getVehicleId());
            double km = 0;
            Store previous = null;
            for (var stop : route.getAssignments()) {
                Store current = stores.get(stop.getStoreId());
                if (current != null) {
                    km += previous == null ? 1 : haversineKm(previous.getLatitude(),
                            previous.getLongitude(), current.getLatitude(), current.getLongitude());
                }
                previous = current;
            }
            double rate = vehicle != null && vehicle.getCostPerKm() > 0 ? vehicle.getCostPerKm() : 1;
            transport = transport.add(BigDecimal.valueOf(km).multiply(BigDecimal.valueOf(rate)));
        }
        return new Cost(transport.setScale(2, RoundingMode.HALF_UP), rental.setScale(2, RoundingMode.HALF_UP),
                own.size(), contracts.size());
    }

    private static final double EARTH_RADIUS_KM = 6371.0;

    private static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }
}
