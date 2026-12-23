package com.delivery.services.optimization;

import com.delivery.domain.model.DeliveryPlan;
import com.delivery.domain.model.Route;
import com.delivery.domain.model.TimeWindow;
import com.delivery.dto.InitializationData;
import com.delivery.dto.ObjectiveScoreBreakdown;
import com.delivery.dto.OptimizationResult;
import com.delivery.dto.OrderAssignmentResult;
import com.delivery.services.validation.ConstraintValidationService;
import com.delivery.services.validation.ValidationResult;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Поиск улучшений плана доставки (Этап 7).
 */
public class OptimizationService {

    public static final int DEFAULT_MAX_ITERATIONS = 50;
    public static final int DEFAULT_MAX_NO_IMPROVEMENT = 15;

    private final ObjectiveFunction objectiveFunction;
    private final ConstraintValidationService validationService;

    public OptimizationService() {
        this.objectiveFunction = new ObjectiveFunction();
        this.validationService = new ConstraintValidationService();
    }

    public OptimizationService(
            ObjectiveFunction objectiveFunction,
            ConstraintValidationService validationService
    ) {
        this.objectiveFunction = objectiveFunction != null ? objectiveFunction : new ObjectiveFunction();
        this.validationService = validationService != null ? validationService : new ConstraintValidationService();
    }

    public void optimize() {
        // Базовый метод без параметров для обратной совместимости.
    }

    public OptimizationResult optimizePlan(DeliveryPlan initialPlan, InitializationData data) {
        return optimizePlan(initialPlan, data, DEFAULT_MAX_ITERATIONS, DEFAULT_MAX_NO_IMPROVEMENT);
    }

    public OptimizationResult optimizePlan(
            DeliveryPlan initialPlan,
            InitializationData data,
            int maxIterations,
            int maxNoImprovement
    ) {
        DeliveryPlan currentPlan = copyPlan(initialPlan);
        ObjectiveScoreBreakdown initialScore = objectiveFunction.evaluate(currentPlan, data);
        ObjectiveScoreBreakdown bestScore = initialScore;

        int iterationsPerformed = 0;
        int acceptedImprovements = 0;
        int noImprovementStreak = 0;

        for (int iter = 1; iter <= maxIterations; iter++) {
            iterationsPerformed = iter;

            DeliveryPlan candidate = bestFleetReplacement(currentPlan, data, bestScore.getTotal());
            if (candidate == null) candidate = generateNeighbor(currentPlan, data, iter);
            if (candidate == null) {
                noImprovementStreak++;
                if (noImprovementStreak >= maxNoImprovement) {
                    break;
                }
                continue;
            }

            ValidationResult validation = validationService.validatePlan(candidate, data);
            if (!validation.isValid()) {
                noImprovementStreak++;
                if (noImprovementStreak >= maxNoImprovement) {
                    break;
                }
                continue;
            }

            ObjectiveScoreBreakdown candidateScore = objectiveFunction.evaluate(candidate, data);
            if (candidateScore.getTotal() < bestScore.getTotal() - 1e-9) {
                currentPlan = candidate;
                bestScore = candidateScore;
                acceptedImprovements++;
                noImprovementStreak = 0;
            } else {
                noImprovementStreak++;
            }

            if (noImprovementStreak >= maxNoImprovement) {
                break;
            }
        }

        currentPlan.setStatus("OPTIMIZED");

        OptimizationResult result = new OptimizationResult();
        result.setOptimizedPlan(currentPlan);
        result.setInitialScore(initialScore);
        result.setFinalScore(bestScore);
        result.setIterationsPerformed(iterationsPerformed);
        result.setAcceptedImprovements(acceptedImprovements);
        result.setSummary(String.format(
                "Iterations=%d, improvements=%d, initial=%s -> final=%s",
                iterationsPerformed,
                acceptedImprovements,
                initialScore,
                bestScore
        ));
        return result;
    }

    private DeliveryPlan bestFleetReplacement(DeliveryPlan plan, InitializationData data, double bestScore) {
        if (data == null || data.getVehicles() == null) return null;
        var used = new java.util.HashSet<String>();
        for (Route route : plan.getRoutes()) used.add(route.getVehicleId());
        DeliveryPlan best = null;
        for (var vehicle : data.getVehicles()) {
            if (!vehicle.getAvailable() || used.contains(vehicle.getId())) continue;
            for (int i = 0; i < plan.getRoutes().size(); i++) {
                var candidate = copyPlan(plan);
                var route = candidate.getRoutes().get(i);
                route.setVehicleId(vehicle.getId());
                route.getAssignments().forEach(stop -> stop.setVehicleId(vehicle.getId()));
                if (!validationService.validatePlan(candidate, data).isValid()) continue;
                double score = objectiveFunction.evaluate(candidate, data).getTotal();
                if (score < bestScore - 1e-9) {
                    best = candidate;
                    bestScore = score;
                }
            }
        }
        return best;
    }

    private DeliveryPlan generateNeighbor(DeliveryPlan basePlan, InitializationData data, int step) {
        if (basePlan == null || basePlan.getRoutes() == null || basePlan.getRoutes().isEmpty()) {
            return null;
        }

        DeliveryPlan neighbor = copyPlan(basePlan);
        List<Route> routes = neighbor.getRoutes();

        int mode = step % 3;
        if (mode == 0) {
            // 0: перестановка двух остановок в маршруте
            for (Route route : routes) {
                List<OrderAssignmentResult> stops = route.getAssignments();
                if (stops.size() >= 2) {
                    int i = step % stops.size();
                    int j = (i + 1) % stops.size();
                    Collections.swap(stops, i, j);
                    return neighbor;
                }
            }
        } else if (mode == 1 && routes.size() >= 2) {
            // 1: перенос заказа между маршрутами
            int fromIdx = step % routes.size();
            int toIdx = (fromIdx + 1) % routes.size();
            Route fromRoute = routes.get(fromIdx);
            Route toRoute = routes.get(toIdx);
            if (!fromRoute.getAssignments().isEmpty()) {
                OrderAssignmentResult moved = fromRoute.getAssignments().remove(0);
                fromRoute.setTotalLoad(Math.max(0.0, fromRoute.getTotalLoad() - moved.getQuantity()));
                moved.setVehicleId(toRoute.getVehicleId());
                toRoute.addAssignment(moved);
                return neighbor;
            }
        }

        // 2: переключение на альтернативное временное окно того же магазина
        if (data != null && data.getTimeWindows() != null && !data.getTimeWindows().isEmpty()) {
            for (Route route : routes) {
                for (OrderAssignmentResult stop : route.getAssignments()) {
                    for (TimeWindow tw : data.getTimeWindows()) {
                        if (tw.getStoreId() != null && tw.getStoreId().equals(stop.getStoreId())
                                && !tw.getId().equals(stop.getTimeWindowId())) {
                            stop.setTimeWindowId(tw.getId());
                            stop.setWindowStart(tw.getStart());
                            stop.setWindowEnd(tw.getEnd());
                            return neighbor;
                        }
                    }
                }
            }
        }

        return null;
    }

    public static DeliveryPlan copyPlan(DeliveryPlan source) {
        if (source == null) {
            return null;
        }
        DeliveryPlan copy = new DeliveryPlan(source.getId(), source.getStatus());
        if (source.getRoutes() != null) {
            for (Route r : source.getRoutes()) {
                Route routeCopy = new Route(r.getId(), r.getVehicleId());
                if (r.getAssignments() != null) {
                    for (OrderAssignmentResult a : r.getAssignments()) {
                        OrderAssignmentResult itemCopy = new OrderAssignmentResult();
                        itemCopy.setOrderId(a.getOrderId());
                        itemCopy.setStoreId(a.getStoreId());
                        itemCopy.setQuantity(a.getQuantity());
                        itemCopy.setPriority(a.getPriority());
                        itemCopy.setStatus(a.getStatus());
                        itemCopy.setVehicleId(a.getVehicleId());
                        itemCopy.setTimeWindowId(a.getTimeWindowId());
                        itemCopy.setWindowStart(a.getWindowStart());
                        itemCopy.setWindowEnd(a.getWindowEnd());
                        itemCopy.setReason(a.getReason());
                        routeCopy.addAssignment(itemCopy);
                    }
                }
                copy.addRoute(routeCopy);
            }
        }
        if (source.getUnassignedOrders() != null) {
            for (OrderAssignmentResult u : source.getUnassignedOrders()) {
                OrderAssignmentResult itemCopy = new OrderAssignmentResult();
                itemCopy.setOrderId(u.getOrderId());
                itemCopy.setStoreId(u.getStoreId());
                itemCopy.setQuantity(u.getQuantity());
                itemCopy.setPriority(u.getPriority());
                itemCopy.setStatus(u.getStatus());
                itemCopy.setVehicleId(u.getVehicleId());
                itemCopy.setTimeWindowId(u.getTimeWindowId());
                itemCopy.setWindowStart(u.getWindowStart());
                itemCopy.setWindowEnd(u.getWindowEnd());
                itemCopy.setReason(u.getReason());
                copy.addUnassignedOrder(itemCopy);
            }
        }
        return copy;
    }
}
