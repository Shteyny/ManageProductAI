package com.delivery.services.scheduling;

import com.delivery.domain.enums.OrderStatus;
import com.delivery.domain.model.*;
import com.delivery.dto.*;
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
        boolean[] windowUsed = new boolean[windows.size()];

        List<Order> orders = new ArrayList<>(data.getOrders());
        orders.sort(Comparator.comparing(order -> !agreed.containsKey(order.getId())));
        for (Order order : orders) {
            var preferred = agreed.get(order.getId());
            OrderAssignmentResult res = new OrderAssignmentResult();
            res.setOrderId(order.getId());
            res.setStoreId(order.getStoreId());
            res.setQuantity(order.getQuantity());
            res.setPriority(order.getPriority());

            int chosenWindow = -1;
            for (int j = 0; j < windows.size(); j++) {
                TimeWindow tw = windows.get(j);
                if (pickupBudget(tw) > 0 && !windowUsed[j] && (tw.getStoreId() == null || tw.getStoreId().equals(order.getStoreId()))) {
                    if (chosenWindow < 0) chosenWindow = j;
                    if (preferred == null || tw.getId().equals(preferred.getTimeWindowId())) {
                        chosenWindow = j;
                        break;
                    }
                }
            }

            if (chosenWindow >= 0) {
                res.setWindowStart(windows.get(chosenWindow).getStart());
                res.setWindowEnd(windows.get(chosenWindow).getEnd());
            }
            int chosenVehicle = -1;
            for (int i = 0; i < vehicles.size(); i++) {
                Vehicle candidate = vehicles.get(i);
                if (chosenWindow >= 0 && candidate.pickupMinutes <= pickupBudget(windows.get(chosenWindow))
                        && remainingCap[i] >= order.getQuantity() && candidate.supports(order)
                        && volume[i] + order.volume <= candidate.volume) {
                    if (chosenVehicle < 0) chosenVehicle = i;
                    if (preferred == null || candidate.getId().equals(preferred.getVehicleId())) {
                        chosenVehicle = i;
                        break;
                    }
                }
            }

            if (chosenVehicle >= 0 && chosenWindow >= 0) {
                remainingCap[chosenVehicle] -= order.getQuantity();
                volume[chosenVehicle] += order.volume;
                windowUsed[chosenWindow] = true;
                Vehicle v = vehicles.get(chosenVehicle);
                TimeWindow tw = windows.get(chosenWindow);
                res.setStatus(OrderStatus.ASSIGNED);
                res.setVehicleId(v.getId());
                res.setTimeWindowId(tw.getId());
                res.setWindowStart(tw.getStart());
                res.setWindowEnd(tw.getEnd());
                res.setReason("Назначено");
            } else {
                res.setStatus(OrderStatus.UNPLACED);
                res.setReason(chosenWindow < 0 ? "Нет окна" : "Нет транспорта");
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
