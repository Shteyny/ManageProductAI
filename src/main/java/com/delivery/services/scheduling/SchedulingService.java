package com.delivery.services.scheduling;

import com.delivery.domain.enums.OrderStatus;
import com.delivery.domain.model.DeliveryPlan;
import com.delivery.domain.model.Route;
import com.delivery.dto.OrderAssignmentResult;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Формирование чернового расписания доставки (диаграмма 2 / Этап 5).
 */
public class SchedulingService {

    public DeliveryPlan createDraftPlan(List<OrderAssignmentResult> results) {
        DeliveryPlan plan = new DeliveryPlan(
                "PLAN-" + UUID.randomUUID().toString().substring(0, 8),
                "DRAFT"
        );

        if (results == null || results.isEmpty()) {
            return plan;
        }

        List<OrderAssignmentResult> sorted = results.stream()
                .sorted(Comparator.comparingInt(OrderAssignmentResult::getPriority))
                .toList();

        Map<String, Route> routesByVehicle = new LinkedHashMap<>();

        for (OrderAssignmentResult item : sorted) {
            if (item.getStatus() == OrderStatus.ASSIGNED && item.getVehicleId() != null) {
                Route route = routesByVehicle.computeIfAbsent(
                        item.getVehicleId(),
                        vehId -> new Route("ROUTE-" + vehId, vehId)
                );
                route.addAssignment(item);
            } else {
                plan.addUnassignedOrder(item);
            }
        }

        routesByVehicle.values().forEach(plan::addRoute);
        return plan;
    }
}