package com.delivery.services.validation;

import com.delivery.domain.enums.OrderStatus;
import com.delivery.domain.model.DeliveryPlan;
import com.delivery.domain.model.Order;
import com.delivery.domain.model.Route;
import com.delivery.domain.model.Store;
import com.delivery.domain.model.TimeWindow;
import com.delivery.domain.model.Vehicle;
import com.delivery.dto.InitializationData;
import com.delivery.dto.OrderAssignmentResult;
import com.delivery.services.scheduling.FleetPlanner;
import com.delivery.services.scheduling.SchedulingService;
import java.util.Map;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstraintValidationServiceTest {

    private final ConstraintValidationService service = new ConstraintValidationService();

    private InitializationData sampleData(double capacity, String start, String end) {
        Store store = new Store();
        store.setId("S001");
        store.setName("Магазин №1");

        Order order = new Order();
        order.setId("O001");
        order.setStoreId("S001");
        order.setQuantity(15);
        order.setPriority(1);

        Vehicle vehicle = new Vehicle();
        vehicle.setId("V001");
        vehicle.setCapacity(capacity);
        vehicle.setAvailable(true);

        TimeWindow tw = new TimeWindow();
        tw.setId("TW001");
        tw.setStoreId("S001");
        tw.setStart(start);
        tw.setEnd(end);

        InitializationData data = new InitializationData();
        data.setStores(List.of(store));
        data.setOrders(List.of(order));
        data.setVehicles(List.of(vehicle));
        data.setTimeWindows(List.of(tw));
        return data;
    }

    private DeliveryPlan validPlan() {
        OrderAssignmentResult item = new OrderAssignmentResult();
        item.setOrderId("O001");
        item.setStoreId("S001");
        item.setQuantity(15);
        item.setPriority(1);
        item.setStatus(OrderStatus.ASSIGNED);
        item.setVehicleId("V001");
        item.setTimeWindowId("TW001");

        Route route = new Route("ROUTE-V001", "V001");
        route.addAssignment(item);

        DeliveryPlan plan = new DeliveryPlan("PLAN-1", "DRAFT");
        plan.addRoute(route);
        return plan;
    }

    @Test
    void skipsOverlappingWindowAndAllowsAdjacentWindowForSameVehicle() {
        var data = sampleData(100, "09:00", "12:00");
        Order second = new Order();
        second.setId("O002");
        second.setStoreId("S001");
        second.setQuantity(10);
        data.setOrders(List.of(data.getOrders().get(0), second));
        TimeWindow conflict = new TimeWindow();
        conflict.setId("TW002");
        conflict.setStart("10:00");
        conflict.setEnd("11:00");
        TimeWindow adjacent = new TimeWindow();
        adjacent.setId("TW003");
        adjacent.setStart("12:00");
        adjacent.setEnd("13:00");
        data.setTimeWindows(List.of(data.getTimeWindows().get(0), conflict, adjacent));

        var assignments = new FleetPlanner().assign(data, Map.of());
        assertEquals("TW003", assignments.get(1).getTimeWindowId());
        var plan = new SchedulingService().createDraftPlan(assignments);
        assertTrue(service.validatePlan(plan, data).isValid());
        assignments.get(1).setTimeWindowId("TW002");
        assertTrue(service.validatePlan(plan, data).getViolations().stream()
                .anyMatch(v -> "VEHICLE_WINDOW_OVERLAP".equals(v.getCode())));
    }

    @Test
    void validPlanPassesValidation() {
        ValidationResult result = service.validatePlan(validPlan(), sampleData(100.0, "09:00", "12:00"));
        assertTrue(result.isValid());
        assertTrue(result.getViolations().isEmpty());
    }

    @Test
    void detectsVehicleCapacityExceeded() {
        DeliveryPlan plan = validPlan();
        plan.getRoutes().get(0).getAssignments().get(0).setQuantity(120.0);

        ValidationResult result = service.validatePlan(plan, sampleData(100.0, "09:00", "12:00"));
        assertFalse(result.isValid());
        assertTrue(result.getViolations().stream()
                .anyMatch(v -> "VEHICLE_CAPACITY_EXCEEDED".equals(v.getCode())));
    }

    @Test
    void detectsInvalidTimeWindowInterval() {
        ValidationResult result = service.validatePlan(validPlan(), sampleData(100.0, "14:00", "12:00"));
        assertFalse(result.isValid());
        assertEquals("INVALID_TIME_WINDOW_INTERVAL", result.getViolations().get(0).getCode());
    }

    @Test
    void detectsTimeWindowConflict() {
        DeliveryPlan plan = validPlan();
        OrderAssignmentResult second = new OrderAssignmentResult();
        second.setOrderId("O002");
        second.setStoreId("S001");
        second.setQuantity(10);
        second.setStatus(OrderStatus.ASSIGNED);
        second.setVehicleId("V001");
        second.setTimeWindowId("TW001");
        plan.getRoutes().get(0).addAssignment(second);

        ValidationResult result = service.validatePlan(plan, sampleData(100.0, "09:00", "12:00"));
        assertFalse(result.isValid());
        assertTrue(result.getViolations().stream()
                .anyMatch(v -> "TIME_WINDOW_CONFLICT".equals(v.getCode())));
    }
}