package com.delivery.services.optimization;

import com.delivery.domain.model.*;
import com.delivery.domain.enums.OrderStatus;
import com.delivery.services.scheduling.FleetPlanner;
import com.delivery.dto.*;
import com.delivery.services.validation.ConstraintValidationService;
import java.util.*;
import static com.delivery.services.optimization.OptimizationService.copyPlan;

/** One independent bidder's search. The coordinator evaluates every returned offer again. */
public final class RouteAuction {
    public static final String BID = "DELIVERY_BID";
    public static final String PREPARE = "DELIVERY_PREPARE";
    public static final String COMMIT = "DELIVERY_COMMIT";
    public static final String CANCEL = "DELIVERY_CANCEL";

    public record Offer(String change, double cost, DeliveryPlan plan) {}
    public record Manifest(List<OrderAssignmentResult> stops, List<Order> orders) {}

    private final ObjectiveFunction objective = new ObjectiveFunction();
    private final ConstraintValidationService validator = new ConstraintValidationService();
    private final InitializationData data;
    private final DeliveryPlan base;
    private ObjectiveScoreBreakdown best;
    private Offer offer;

    public RouteAuction(OptimizationRequest request) {
        base = request.getPlan();
        data = request.getData();

    }

    private void consider(DeliveryPlan plan, String change) {
        if (!validator.validatePlan(plan, data).isValid()) return;
        var score = objective.evaluate(plan, data);
        if (best == null || score.getW() < best.getW() || score.getW() == best.getW() && score.getTotal() < best.getTotal()) {
            best = score;
            offer = new Offer(change, score.getW(), plan);
        }
    }

    private Route route(DeliveryPlan plan, String id) {
        return plan.getRoutes().stream().filter(r -> id.equals(r.getVehicleId())).findFirst().orElse(null);
    }

    public Offer vehicleBid(Vehicle vehicle) {
        if (!vehicle.getAvailable()) return null;
        String id = vehicle.getId();
        Route target = route(base, id);
        for (int i = 0; i < base.getRoutes().size(); i++) {
            Route source = base.getRoutes().get(i);
            if (target == null) {
                var plan = copyPlan(base);
                Route replacement = plan.getRoutes().get(i);
                replacement.setVehicleId(id);
                replacement.setId("ROUTE-" + id);
                replacement.getAssignments().forEach(stop -> stop.setVehicleId(id));
                consider(plan, "replace " + source.getVehicleId() + " with " + id);
            }
            int size = target == null ? 0 : target.getAssignments().size();
            for (int j = 0; j < source.getAssignments().size(); j++) {
                if (source.getAssignments().get(j).getQuantity() > vehicle.getCapacity()) continue;
                for (int k = 0; k <= size; k++) {
                    if (source == target && (k == j || k == size)) continue;
                    var plan = copyPlan(base);
                    var from = plan.getRoutes().get(i);
                    var to = route(plan, id);
                    if (to == null) {
                        to = new Route("ROUTE-" + id, id);
                        plan.addRoute(to);
                    }
                    var moved = from.getAssignments().remove(j);
                    from.setTotalLoad(from.getTotalLoad() - moved.getQuantity());
                    moved.setVehicleId(id);
                    to.getAssignments().add(k, moved);
                    to.setTotalLoad(to.getTotalLoad() + moved.getQuantity());
                    if (from.getAssignments().isEmpty()) plan.getRoutes().remove(from);
                    consider(plan, "move " + moved.getOrderId() + " to " + id + " at " + k);
                }
            }
        }
        return offer;
    }

    private void assignWindow(OrderAssignmentResult stop, TimeWindow window) {
        stop.setTimeWindowId(window.getId());
        stop.setWindowStart(window.getStart());
        stop.setWindowEnd(window.getEnd());
    }

    private boolean matches(TimeWindow window, String store) {
        return (window.getStoreId() == null || window.getStoreId().equals(store))
                && FleetPlanner.pickupBudget(window) > 0;
    }

    // A waiting order may also free a suitable slot by moving its occupant to a spare one.
    private Offer placementBid(Order order, int index) {
        Map<String, OrderAssignmentResult> occupied = new HashMap<>();
        for (Route r : base.getRoutes())
            for (var stop : r.getAssignments()) occupied.put(stop.getTimeWindowId(), stop);
        var free = data.getTimeWindows().stream().filter(w -> !occupied.containsKey(w.getId())).toList();
        if (free.isEmpty()) return null;
        for (var window : data.getTimeWindows()) {
            if (!matches(window, order.getStoreId())) continue;
            var occupant = occupied.get(window.getId());
            if (occupant == null) {
                tryVehicles(base, order, index, window);
                continue;
            }
            for (var spare : free) {
                if (!matches(spare, occupant.getStoreId())) continue;
                var shifted = copyPlan(base);
                for (var r : shifted.getRoutes())
                    for (var stop : r.getAssignments())
                        if (stop.getOrderId().equals(occupant.getOrderId())) assignWindow(stop, spare);
                tryVehicles(shifted, order, index, window);
            }
        }
        return offer;
    }

    private void tryVehicles(DeliveryPlan source, Order order, int index, TimeWindow window) {
        for (var vehicle : data.getVehicles()) {
            if (!vehicle.getAvailable() || !vehicle.supports(order)
                    || vehicle.pickupMinutes > FleetPlanner.pickupBudget(window)) continue;
            String id = vehicle.getId();
            var current = route(source, id);
            if ((current == null ? 0 : current.getTotalLoad()) + order.getQuantity() > vehicle.getCapacity()) continue;
            int size = current == null ? 0 : current.getAssignments().size();
            for (int position = 0; position <= size; position++) {
                var plan = copyPlan(source);
                var target = route(plan, id);
                if (target == null) {
                    target = new Route("ROUTE-" + id, id);
                    plan.addRoute(target);
                }
                var stop = plan.getUnassignedOrders().remove(index);
                assignWindow(stop, window);
                stop.setVehicleId(id);
                stop.setStatus(OrderStatus.ASSIGNED);
                stop.setReason("Назначено при оптимизации");
                target.getAssignments().add(position, stop);
                target.setTotalLoad(target.getTotalLoad() + stop.getQuantity());
                consider(plan, "place " + order.getId() + " on " + id + " in " + window.getId());
            }
        }
    }

    public Offer orderBid(Order order) {
        for (int i = 0; i < base.getUnassignedOrders().size(); i++) {
            if (order.getId().equals(base.getUnassignedOrders().get(i).getOrderId()))
                return placementBid(order, i);
        }
        for (TimeWindow window : data.getTimeWindows()) {
            if (window.getStoreId() != null && !window.getStoreId().equals(order.getStoreId())) continue;
            var plan = copyPlan(base);
            for (Route route : plan.getRoutes()) {
                for (var stop : route.getAssignments()) {
                    if (!order.getId().equals(stop.getOrderId()) || window.getId().equals(stop.getTimeWindowId())) continue;
                    assignWindow(stop, window);
                    consider(plan, "reschedule " + order.getId() + " to " + window.getId());
                }
            }
        }
        return offer;
    }
}
