package com.delivery.services.optimization;

import com.delivery.domain.model.*;
import com.delivery.dto.InitializationData;
import com.delivery.dto.optimization.*;
import java.util.*;

/** W/T отключены до появления расстояний и предпочтений времени; допустимые G равны нулю. */
public class PlanEvaluator {
    public PlanScore evaluate(DeliveryPlan plan, InitializationData data, OptimizationOptions options) {
        Map<String, Double> load = new HashMap<>();
        Set<String> assigned = new HashSet<>();
        plan.getResults().forEach(result -> {
            if (result.assignment() != null) {
                assigned.add(result.orderId());
                load.merge(result.assignment().vehicleId(), (double) result.assignment().quantity(), Double::sum);
            }
        });
        List<Double> ratios = new ArrayList<>();
        double unused = 0;
        int used = 0;
        for (Vehicle vehicle : safe(data.getVehicles())) {
            if (!vehicle.getAvailable() || !Double.isFinite(vehicle.getCapacity()) || vehicle.getCapacity() <= 0) continue;
            double ratio = load.getOrDefault(vehicle.getId(), 0.0) / vehicle.getCapacity();
            ratios.add(ratio);
            if (ratio > 0) { unused += 1 - ratio; used++; }
        }
        double mean = ratios.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double imbalance = 4 * ratios.stream().mapToDouble(ratio -> Math.pow(ratio - mean, 2)).average().orElse(0);
        double waste = used == 0 ? 0 : unused / used;
        int unplaced = 0;
        long priority = 0;
        for (Order order : safe(data.getOrders())) {
            if (!assigned.contains(order.getId())) { unplaced++; priority += 1L + Math.max(0, order.getPriority()); }
        }
        double objective = new ObjectiveFunction().calculate(0, imbalance, 0, 0, waste,
                0, options.loadWeight(), 0, 0, options.capacityWeight());
        return new PlanScore(unplaced, priority, 0, imbalance, 0, 0, waste, objective);
    }

    /** Ни один ранее назначенный заказ не должен исчезнуть ради уменьшения F. */
    public boolean preservesAssignments(DeliveryPlan baseline, DeliveryPlan candidate) {
        Set<String> assigned = new HashSet<>();
        candidate.getResults().stream().filter(r -> r.assignment() != null).forEach(r -> assigned.add(r.orderId()));
        return baseline.getResults().stream().filter(r -> r.assignment() != null).allMatch(r -> assigned.contains(r.orderId()));
    }

    private <T> List<T> safe(List<T> list) { return list == null ? List.of() : list; }
}
