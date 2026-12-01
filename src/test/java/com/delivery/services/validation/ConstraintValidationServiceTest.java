package com.delivery.services.validation;

import com.delivery.domain.model.*;
import com.delivery.dto.InitializationData;
import com.delivery.dto.scheduling.OrderPlanningResult;
import com.delivery.dto.scheduling.PlanningOptions;
import com.delivery.dto.validation.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;
import static com.delivery.dto.validation.ConstraintCode.*;
import static org.junit.jupiter.api.Assertions.*;

class ConstraintValidationServiceTest {
    private final ConstraintValidationService validator = new ConstraintValidationService();
    private final PlanningOptions options = new PlanningOptions(30);
    private record Fixture(InitializationData data, DeliveryPlan plan) {}

    private DeliveryAssignment assignment(String id, int start) {
        return new DeliveryAssignment("key-" + id, id, "S", "V", "TW", 5, start, start + 30);
    }

    private Fixture fixture() {
        InitializationData data = new InitializationData();
        Store store = new Store(); store.setId("S");
        Vehicle vehicle = new Vehicle(); vehicle.setId("V"); vehicle.setCapacity(10); vehicle.setAvailable(true);
        TimeWindow window = new TimeWindow(); window.setId("TW"); window.setStoreId("S"); window.setStart("09:00"); window.setEnd("11:00");
        List<Order> orders = new ArrayList<>();
        for (String id : List.of("A", "B")) {
            Order order = new Order(); order.setId(id); order.setStoreId("S"); order.setQuantity(5); orders.add(order);
        }
        data.setOrders(orders); data.setStores(List.of(store)); data.setVehicles(List.of(vehicle)); data.setTimeWindows(List.of(window));
        DeliveryPlan plan = new DeliveryPlan(); plan.setId("plan"); plan.setStatus("DRAFT");
        Fixture fixture = new Fixture(data, plan);
        setAssignments(fixture, List.of(assignment("A", 540), assignment("B", 570)));
        return fixture;
    }

    private void setAssignments(Fixture fixture, List<DeliveryAssignment> assignments) {
        fixture.plan().setResults(assignments.stream().map(OrderPlanningResult::assigned).toList());
        List<RouteStop> stops = new ArrayList<>();
        for (DeliveryAssignment assignment : assignments) stops.add(new RouteStop(stops.size() + 1, assignment));
        Route route = new Route(); route.setId("route"); route.setVehicleId("V"); route.setStops(stops);
        fixture.plan().setRoutes(assignments.isEmpty() ? List.of() : List.of(route));
    }

    private ValidationReport validate(Fixture fixture) { return validator.validate(fixture.plan(), fixture.data(), options); }
    private boolean has(ValidationReport report, ConstraintCode code) {
        return report.violations().stream().anyMatch(violation -> violation.code() == code);
    }

    @Test void acceptsFullPlanWithoutMutatingIt() {
        Fixture fixture = fixture();
        ValidationReport report = validate(fixture);
        assertTrue(report.isValid(), report.toString());
        assertEquals("DRAFT", fixture.plan().getStatus());
        assertNull(fixture.plan().getValidationReport());
        assertThrows(UnsupportedOperationException.class, () -> report.violations().add(null));
    }

    @ParameterizedTest
    @EnumSource(value = ConstraintCode.class, names = {"CAPACITY_EXCEEDED", "VEHICLE_UNAVAILABLE", "UNKNOWN_VEHICLE",
            "UNKNOWN_STORE", "UNKNOWN_TIME_WINDOW", "STORE_MISMATCH", "QUANTITY_MISMATCH", "WINDOW_MISMATCH",
            "WINDOW_BOUNDS", "UNKNOWN_ORDER", "DUPLICATE_RESERVATION"})
    void detectsResourceAndAssignmentViolations(ConstraintCode code) {
        Fixture fixture = fixture();
        switch (code) {
            case CAPACITY_EXCEEDED -> fixture.data().getVehicles().get(0).setCapacity(9);
            case VEHICLE_UNAVAILABLE -> fixture.data().getVehicles().get(0).setAvailable(false);
            case UNKNOWN_VEHICLE -> fixture.data().setVehicles(List.of());
            case UNKNOWN_STORE -> fixture.data().setStores(List.of());
            case UNKNOWN_TIME_WINDOW -> fixture.data().setTimeWindows(List.of());
            case STORE_MISMATCH -> fixture.data().getOrders().get(0).setStoreId("OTHER");
            case QUANTITY_MISMATCH -> fixture.data().getOrders().get(0).setQuantity(6);
            case WINDOW_MISMATCH -> fixture.data().getTimeWindows().get(0).setStoreId("OTHER");
            case WINDOW_BOUNDS -> fixture.data().getTimeWindows().get(0).setStart("09:15");
            case UNKNOWN_ORDER -> fixture.data().setOrders(List.of(fixture.data().getOrders().get(0)));
            case DUPLICATE_RESERVATION -> setAssignments(fixture, List.of(assignment("A", 540),
                    new DeliveryAssignment("key-A", "B", "S", "V", "TW", 5, 570, 600)));
        }
        ValidationReport report = validate(fixture);
        assertFalse(report.isValid());
        assertTrue(has(report, code), report.toString());
    }

    @Test void checksVehicleConflictsAcrossDifferentRoutesAndWindows() {
        Fixture fixture = fixture();
        TimeWindow second = new TimeWindow(); second.setId("SECOND"); second.setStoreId("S"); second.setStart("09:00"); second.setEnd("11:00");
        fixture.data().setTimeWindows(List.of(fixture.data().getTimeWindows().get(0), second));
        setAssignments(fixture, List.of(assignment("A", 540),
                new DeliveryAssignment("key-B", "B", "S", "V", "SECOND", 5, 555, 585)));
        ValidationReport report = validate(fixture);
        assertTrue(has(report, VEHICLE_OVERLAP), report.toString());
        assertFalse(has(report, WINDOW_OVERLAP));
        assertEquals(List.of("A", "B"), report.affectedOrderIds());
    }

    @Test void checksWindowConflictsBetweenDifferentVehicles() {
        Fixture fixture = fixture();
        Vehicle second = new Vehicle(); second.setId("SECOND"); second.setCapacity(10); second.setAvailable(true);
        fixture.data().setVehicles(List.of(fixture.data().getVehicles().get(0), second));
        DeliveryAssignment b = new DeliveryAssignment("key-B", "B", "S", "SECOND", "TW", 5, 555, 585);
        setAssignments(fixture, List.of(assignment("A", 540), b));
        ValidationReport report = validate(fixture);
        assertTrue(has(report, WINDOW_OVERLAP), report.toString());
        assertFalse(has(report, VEHICLE_OVERLAP));
    }

    @ParameterizedTest
    @EnumSource(value = ConstraintCode.class, names = {"DUPLICATE_ORDER_RESULT", "MISSING_ORDER_RESULT", "INVALID_ROUTE",
            "ROUTE_MISMATCH", "MISSING_ROUTE_STOP", "DUPLICATE_ROUTE_STOP", "PLAN_STATUS_MISMATCH"})
    void detectsIncompleteOrInconsistentRoutesAndResults(ConstraintCode code) {
        Fixture fixture = fixture();
        Route route = fixture.plan().getRoutes().get(0);
        var first = route.getStops().get(0);
        var second = route.getStops().get(1);
        switch (code) {
            case DUPLICATE_ORDER_RESULT -> fixture.plan().setResults(List.of(fixture.plan().getResults().get(0),
                    fixture.plan().getResults().get(0), fixture.plan().getResults().get(1)));
            case MISSING_ORDER_RESULT -> fixture.plan().setResults(List.of(fixture.plan().getResults().get(0)));
            case INVALID_ROUTE -> route.setStops(List.of(new RouteStop(2, first.assignment()), second));
            case ROUTE_MISMATCH -> route.setVehicleId("OTHER");
            case MISSING_ROUTE_STOP -> route.setStops(List.of(first));
            case DUPLICATE_ROUTE_STOP -> route.setStops(List.of(first, second, new RouteStop(3, second.assignment())));
            case PLAN_STATUS_MISMATCH -> fixture.plan().setStatus("PARTIAL");
        }
        assertTrue(has(validate(fixture), code), validate(fixture).toString());
    }

    @Test void rejectsWrongDurationAndInvalidSourceWindow() {
        Fixture fixture = fixture();
        assertTrue(has(validator.validate(fixture.plan(), fixture.data(), new PlanningOptions(15)), DURATION_MISMATCH));
        fixture.data().getTimeWindows().get(0).setEnd("broken");
        assertTrue(has(validate(fixture), INVALID_INPUT));
        fixture.data().getTimeWindows().get(0).setEnd("11:00");
        fixture.data().setOrders(List.of(fixture.data().getOrders().get(0), fixture.data().getOrders().get(0)));
        assertTrue(has(validate(fixture), INVALID_INPUT));
        assertTrue(has(validator.validate(null, fixture.data(), options), INVALID_INPUT));
    }

    @Test void acceptsExplicitUnplacedPartialAndEmptyPlans() {
        Fixture fixture = fixture();
        fixture.plan().setResults(List.of(OrderPlanningResult.unplaced("A", "Нет ресурса"), OrderPlanningResult.unplaced("B", "Нет ресурса")));
        fixture.plan().setRoutes(List.of()); fixture.plan().setStatus("UNPLACED");
        assertTrue(validate(fixture).isValid(), validate(fixture).toString());
        setAssignments(fixture, List.of(assignment("A", 540)));
        fixture.plan().setResults(List.of(OrderPlanningResult.assigned(assignment("A", 540)), OrderPlanningResult.unplaced("B", "Нет ресурса")));
        fixture.plan().setStatus("PARTIAL");
        assertTrue(validate(fixture).isValid(), validate(fixture).toString());
        fixture.data().setOrders(List.of()); fixture.plan().setResults(List.of()); fixture.plan().setRoutes(List.of()); fixture.plan().setStatus("DRAFT");
        assertTrue(validate(fixture).isValid(), validate(fixture).toString());
    }
}
