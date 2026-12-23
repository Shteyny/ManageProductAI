package com.delivery.services.scheduling;

import com.delivery.domain.enums.OrderStatus;
import com.delivery.domain.model.*;
import com.delivery.dto.*;
import java.time.LocalTime;
import java.util.*;

public class FleetPlanner {
    public List<OrderAssignmentResult> assign(InitializationData data, Map<String, OrderAssignmentResult> agreed) {
        List<OrderAssignmentResult> results = new ArrayList<>();
        if (data == null || data.getOrders() == null) {
            return results;
        }

        List<Vehicle> vehicles = data.getVehicles() != null
                ? data.getVehicles().stream().filter(v -> Boolean.TRUE.equals(v.getAvailable())).toList()
                : List.of();
        List<TimeWindow> windows = data.getTimeWindows() != null
                ? data.getTimeWindows() : List.of();

        double[] volume = new double[vehicles.size()];
        double[] remainingCap = new double[vehicles.size()];
        for (int i = 0; i < vehicles.size(); i++) {
            remainingCap[i] = vehicles.get(i).getCapacity();
        }
        Set<String> usedWindows = new HashSet<>();
        Map<String, VehicleCalendar> calendars = new HashMap<>();
        for (Vehicle vehicle : vehicles) {
            calendars.put(vehicle.getId(), new VehicleCalendar());
        }

        List<Order> orders = new ArrayList<>(data.getOrders());
        orders.sort(Comparator.comparing(order -> !agreed.containsKey(order.getId())));
        for (Order order : orders) {
            var preferred = agreed.get(order.getId());
            OrderAssignmentResult res = new OrderAssignmentResult();
            res.setOrderId(order.getId());
            res.setStoreId(order.getStoreId());
            res.setQuantity(order.getQuantity());
            res.setPriority(order.getPriority());

            TimeWindow chosenWindow = null;
            int chosenVehicle = -1;
            int bestRank = -1;
            int rentalBudget = 0;
            for (TimeWindow window : windows) {
                if (usedWindows.contains(window.getId())) continue;
                if (window.getStoreId() != null && !window.getStoreId().equals(order.getStoreId())) continue;
                int budget = pickupBudget(window);
                if (budget <= 0) continue;
                // Если собственная машина не найдена, запросим аренду для самого длинного окна.
                if (budget > rentalBudget) {
                    rentalBudget = budget;
                    res.setWindowStart(window.getStart());
                    res.setWindowEnd(window.getEnd());
                }
                LocalTime start = LocalTime.parse(window.getStart().trim());
                LocalTime end = LocalTime.parse(window.getEnd().trim());
                for (int i = 0; i < vehicles.size(); i++) {
                    Vehicle candidate = vehicles.get(i);
                    if (candidate.pickupMinutes > budget || remainingCap[i] < order.getQuantity()
                            || !candidate.supports(order) || volume[i] + order.volume > candidate.volume
                            || !calendars.get(candidate.getId()).isFree(start, end)) continue;

                    int rank = 0;
                    if (preferred != null) {
                        if (window.getId().equals(preferred.getTimeWindowId())) rank += 2;
                        if (candidate.getId().equals(preferred.getVehicleId())) rank++;
                    }
                    if (rank > bestRank) {
                        bestRank = rank;
                        chosenWindow = window;
                        chosenVehicle = i;
                    }
                }
            }

            if (chosenVehicle >= 0) {
                remainingCap[chosenVehicle] -= order.getQuantity();
                volume[chosenVehicle] += order.volume;
                usedWindows.add(chosenWindow.getId());
                Vehicle v = vehicles.get(chosenVehicle);
                TimeWindow tw = chosenWindow;
                calendars.get(v.getId()).reserve(LocalTime.parse(tw.getStart().trim()), LocalTime.parse(tw.getEnd().trim()));
                res.setStatus(OrderStatus.ASSIGNED);
                res.setVehicleId(v.getId());
                res.setTimeWindowId(tw.getId());
                res.setWindowStart(tw.getStart());
                res.setWindowEnd(tw.getEnd());
                res.setReason("Назначено");
            } else {
                res.setStatus(OrderStatus.UNPLACED);
                res.setReason(rentalBudget == 0 ? "Нет окна" : "Нет транспорта");
            }

            results.add(res);
        }

        return results;
    }

    public static int pickupBudget(TimeWindow window) {
        return pickupBudget(window.getStart(), window.getEnd());
    }

    static int pickupBudget(String start, String end) {
        if (start == null || end == null) return 0;
        try {
            return (int) java.time.Duration.between(java.time.LocalTime.parse(start.trim()),
                    java.time.LocalTime.parse(end.trim())).toMinutes();
        } catch (java.time.DateTimeException error) {
            return 0;
        }
    }
}
