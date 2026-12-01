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
