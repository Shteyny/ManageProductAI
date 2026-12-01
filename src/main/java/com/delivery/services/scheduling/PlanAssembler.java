package com.delivery.services.scheduling;

import com.delivery.domain.enums.OrderStatus;
import com.delivery.domain.model.*;
import com.delivery.dto.scheduling.OrderPlanningResult;
import java.util.*;

/** Единая сборка плана для диспетчера и независимых предложений оптимизатора. */
public final class PlanAssembler {
    private PlanAssembler() {}
    public static DeliveryPlan assemble(String id, List<OrderPlanningResult> results) {
        DeliveryPlan plan = new DeliveryPlan();
        plan.setId(id);
        plan.setResults(results);
        long assigned = results.stream().filter(r -> r.status() == OrderStatus.ASSIGNED).count();
        plan.setStatus(assigned == results.size() ? "DRAFT" : assigned == 0 ? "UNPLACED" : "PARTIAL");
        Map<String, List<DeliveryAssignment>> byVehicle = new TreeMap<>();
        for (OrderPlanningResult result : results) {
            if (result.assignment() != null) byVehicle.computeIfAbsent(result.assignment().vehicleId(), ignored -> new ArrayList<>()).add(result.assignment());
        }
        List<Route> routes = new ArrayList<>();
        byVehicle.forEach((vehicleId, assignments) -> {
            assignments.sort(Comparator.comparingInt(DeliveryAssignment::startMinute).thenComparing(DeliveryAssignment::orderId));
            List<RouteStop> stops = new ArrayList<>();
            for (DeliveryAssignment assignment : assignments) stops.add(new RouteStop(stops.size() + 1, assignment));
            Route route = new Route(); route.setId(id + "-" + vehicleId); route.setVehicleId(vehicleId); route.setStops(stops);
            routes.add(route);
        });
        plan.setRoutes(routes);
        return plan;
    }
}
