package com.delivery.services.optimization;

import com.delivery.domain.model.*;
import com.delivery.dto.InitializationData;
import com.delivery.dto.optimization.*;
import com.delivery.dto.scheduling.*;
import com.delivery.services.scheduling.PlanAssembler;
import com.delivery.services.scheduling.PlacementRules;
import com.delivery.services.validation.ConstraintValidationService;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** Ограниченный локальный поиск: перенос заказа в другую пару автомобиль/окно/интервал. */
public class OptimizationService {
    private final LongSupplier nanoTime;
    public OptimizationService() { this(System::nanoTime); }
    public OptimizationService(LongSupplier nanoTime) { this.nanoTime = nanoTime; }

    public OptimizationResult optimize(OptimizationRequest request) {
        var validator = new ConstraintValidationService();
        if (!validator.validate(request.plan(), request.data(), request.planningOptions()).isValid()) {
            throw new IllegalArgumentException("Оптимизировать можно только допустимый исходный план.");
        }
        PlanEvaluator evaluator = new PlanEvaluator();
        PlanScore initial = evaluator.evaluate(request.plan(), request.data(), request.options());
        DeliveryPlan best = PlanAssembler.assemble(request.plan().getId(), request.plan().getResults());
        PlanScore score = initial;
        int evaluated = 0;
        int accepted = 0;
        String stop = "ITERATION_LIMIT";
        long deadline = nanoTime.getAsLong() + TimeUnit.MILLISECONDS.toNanos(request.options().timeLimitMillis());
        List<Order> orders = safe(request.data().getOrders()).stream()
                .sorted(Comparator.comparingInt(Order::getPriority).reversed().thenComparing(Order::getId)).toList();
        search:
        for (int iteration = 0; iteration < request.options().maxIterations(); iteration++) {
            boolean improved = false;
            for (Order order : orders) {
                if (order.getQuantity() <= 0 || order.getStoreId() == null || order.getStoreId().isBlank()) continue;
                List<DeliveryAssignment> others = best.getResults().stream().filter(r -> r.assignment() != null && !order.getId().equals(r.orderId()))
                        .map(OrderPlanningResult::assignment).toList();
                for (Vehicle vehicle : safe(request.data().getVehicles()).stream().sorted(Comparator.comparing(Vehicle::getId)).toList()) {
                    for (TimeWindow window : safe(request.data().getTimeWindows()).stream().sorted(Comparator.comparing(TimeWindow::getId)).toList()) {
                        if (nanoTime.getAsLong() >= deadline) { stop = "TIME_LIMIT"; break search; }
                        if (evaluated >= request.options().maxCandidates()) { stop = "CANDIDATE_LIMIT"; break search; }
                        List<DeliveryAssignment> candidates = candidate(order, vehicle, window, others, request.planningOptions(), request.data());
                        for (DeliveryAssignment assignment : candidates) {
                            List<OrderPlanningResult> results = new ArrayList<>();
                            for (OrderPlanningResult result : best.getResults()) {
                                results.add(order.getId().equals(result.orderId()) ? OrderPlanningResult.assigned(assignment) : result);
                            }
                            DeliveryPlan proposal = PlanAssembler.assemble(best.getId(), results);
                            evaluated++;
                            if (!validator.validate(proposal, request.data(), request.planningOptions()).isValid()
                                    || !evaluator.preservesAssignments(best, proposal)) continue;
                            PlanScore proposedScore = evaluator.evaluate(proposal, request.data(), request.options());
                            if (proposedScore.compareTo(score) < 0) {
                                best = proposal; score = proposedScore; accepted++; improved = true;
                                // Занятость для следующего заказа будет рассчитана по принятому плану.
                                break;
                            }
                        }
                    }
                }
            }
            if (!improved) { stop = "LOCAL_MINIMUM"; break; }
        }
        best.setValidationReport(validator.validate(best, request.data(), request.planningOptions()));
        return new OptimizationResult(best, new OptimizationReport(initial, score, evaluated, accepted, stop, false));
    }

    private List<DeliveryAssignment> candidate(Order order, Vehicle vehicle, TimeWindow window,
                                               List<DeliveryAssignment> others, PlanningOptions options, InitializationData data) {
        if (!vehicle.getAvailable() || !Double.isFinite(vehicle.getCapacity()) || vehicle.getCapacity() <= 0
                || !Objects.equals(order.getStoreId(), window.getStoreId())) return List.of();
        double used = others.stream().filter(a -> vehicle.getId().equals(a.vehicleId())).mapToDouble(DeliveryAssignment::quantity).sum();
        List<TimeSlot> vehicleSlots = others.stream().filter(a -> vehicle.getId().equals(a.vehicleId()))
                .map(a -> new TimeSlot(a.startMinute(), a.endMinute())).toList();
        List<TimeSlot> windowSlots = others.stream().filter(a -> window.getId().equals(a.timeWindowId()))
                .map(a -> new TimeSlot(a.startMinute(), a.endMinute())).toList();
        VehicleOffer offer = new VehicleOffer(vehicle.getId(), true, vehicle.getCapacity() - used, vehicleSlots, others.stream().filter(a -> vehicle.getId().equals(a.vehicleId())).toList());
        WindowOffer windowOffer = new WindowOffer(window.getId(), window.getStoreId(), PlacementRules.minute(window.getStart()),
                PlacementRules.minute(window.getEnd()), windowSlots);
        Map<String, Store> stores = new HashMap<>(); for (Store store : safe(data.getStores())) stores.put(store.getId(), store);
        return PlacementRules.candidates(order, List.of(offer), List.of(windowOffer), options, stores);
    }

    private <T> List<T> safe(List<T> list) { return list == null ? List.of() : list; }
}
