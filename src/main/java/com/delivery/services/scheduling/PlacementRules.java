package com.delivery.services.scheduling;

import com.delivery.domain.model.DeliveryAssignment;
import com.delivery.domain.model.Order;
import com.delivery.dto.scheduling.TimeSlot;
import com.delivery.dto.scheduling.VehicleOffer;
import com.delivery.dto.scheduling.WindowOffer;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

/** Детерминированный жадный подбор свободного интервала разгрузки. */
public final class PlacementRules {
    private PlacementRules() {}

    public static int minute(String time) {
        if ("24:00".equals(time)) return 1440;
        LocalTime parsed = LocalTime.parse(time);
        if (parsed.getSecond() != 0 || parsed.getNano() != 0) {
            throw new IllegalArgumentException("Время должно быть задано с точностью до минуты.");
        }
        return parsed.getHour() * 60 + parsed.getMinute();
    }

    public static List<DeliveryAssignment> candidates(Order order, List<VehicleOffer> vehicles,
            List<WindowOffer> windows, com.delivery.dto.scheduling.PlanningOptions options,
            java.util.Map<String, com.delivery.domain.model.Store> stores) {
        List<DeliveryAssignment> result = new ArrayList<>();
        var travel = new com.delivery.services.travel.TravelTimeService();
        for (VehicleOffer vehicle : vehicles) for (WindowOffer window : windows) {
            if (!vehicle.available() || vehicle.remainingCapacity() < order.getQuantity() || !order.getStoreId().equals(window.storeId())) continue;
            int start = window.startMinute();
            var occupied = Stream.concat(vehicle.occupied().stream(), window.occupied().stream())
                    .sorted(Comparator.comparingInt(TimeSlot::startMinute)).toList();
            while ((long) start + options.serviceMinutes() <= window.endMinute()) {
                int nextStart = start;
                for (var slot : occupied) if (start < slot.endMinute() && slot.startMinute() < start + options.serviceMinutes()) {
                    nextStart = slot.endMinute(); break;
                }
                if (nextStart != start) { start = nextStart; continue; }
                DeliveryAssignment previous = null, next = null;
                for (var assignment : vehicle.assignments().stream().sorted(Comparator.comparingInt(DeliveryAssignment::startMinute)).toList()) {
                    if (assignment.endMinute() <= start) previous = assignment;
                    else if (assignment.startMinute() >= start + options.serviceMinutes()) { next = assignment; break; }
                }
                if (previous != null) {
                    long arrival = (long) previous.endMinute() + travel.minutes(previous.storeId(), order.getStoreId(), stores, options.averageSpeedKmh());
                    if (arrival > window.endMinute()) break;
                    if (arrival > start) { start = (int) arrival; continue; }
                }
                if (next != null && (long) start + options.serviceMinutes()
                        + travel.minutes(order.getStoreId(), next.storeId(), stores, options.averageSpeedKmh()) > next.startMinute()) {
                    start = next.endMinute(); continue;
                }
                result.add(new DeliveryAssignment(UUID.randomUUID().toString(), order.getId(), order.getStoreId(),
                        vehicle.vehicleId(), window.timeWindowId(), order.getQuantity(), start, start + options.serviceMinutes()));
                break;
            }
        }
        return result.stream().sorted(Comparator.comparingInt(DeliveryAssignment::startMinute)
                .thenComparing(DeliveryAssignment::vehicleId).thenComparing(DeliveryAssignment::timeWindowId)).toList();
    }

    public static List<DeliveryAssignment> candidates(Order order, List<VehicleOffer> vehicles,
                                                       List<WindowOffer> windows, int serviceMinutes) {
        if (order.getId() == null || order.getId().isBlank() || order.getQuantity() <= 0
                || order.getStoreId() == null || order.getStoreId().isBlank()
                || serviceMinutes <= 0 || serviceMinutes > 1440) {
            throw new IllegalArgumentException("Некорректные данные заказа или длительность разгрузки.");
        }
        List<DeliveryAssignment> candidates = new ArrayList<>();
        for (VehicleOffer vehicle : vehicles) {
            if (!vehicle.available() || !Double.isFinite(vehicle.remainingCapacity())
                    || vehicle.remainingCapacity() < order.getQuantity()) continue;
            for (WindowOffer window : windows) {
                if (!order.getStoreId().equals(window.storeId())) continue;
                List<TimeSlot> occupied = Stream.concat(vehicle.occupied().stream(), window.occupied().stream())
                        .sorted(Comparator.comparingInt(TimeSlot::startMinute)).toList();
                int start = window.startMinute();
                for (TimeSlot slot : occupied) {
                    if (start + serviceMinutes <= slot.startMinute()) break;
                    if (start < slot.endMinute()) start = slot.endMinute();
                }
                if (start + serviceMinutes <= window.endMinute()) {
                    candidates.add(new DeliveryAssignment(UUID.randomUUID().toString(), order.getId(),
                            order.getStoreId(), vehicle.vehicleId(), window.timeWindowId(), order.getQuantity(),
                            start, start + serviceMinutes));
                }
            }
        }
        return candidates.stream().sorted(Comparator.comparingInt(DeliveryAssignment::startMinute)
                .thenComparing(DeliveryAssignment::vehicleId).thenComparing(DeliveryAssignment::timeWindowId)).toList();
    }
}
