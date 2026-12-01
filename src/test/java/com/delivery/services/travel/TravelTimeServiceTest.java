package com.delivery.services.travel;

import com.delivery.domain.model.*;
import com.delivery.dto.scheduling.*;
import com.delivery.services.scheduling.PlacementRules;
import com.delivery.services.scheduling.PlanAssembler;
import com.delivery.services.validation.ConstraintValidationService;
import com.delivery.dto.InitializationData;
import com.delivery.dto.validation.ConstraintCode;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TravelTimeServiceTest {
    private Map<String, Store> stores() {
        Store a = new Store(); a.setId("A"); Store b = new Store(); b.setId("B"); b.setLongitude(1);
        return Map.of("A", a, "B", b);
    }
    @Test void calculatesDistanceMinutesAndZeroDistance() {
        var service = new TravelTimeService();
        assertEquals(111.195, service.distanceKm("A", "B", stores()), .001);
        assertEquals(112, service.minutes("A", "B", stores(), 60));
        assertEquals(0, service.minutes("A", "A", stores(), 60));
        assertEquals(223, service.minutes("A", "B", stores(), 30));
        assertThrows(IllegalArgumentException.class, () -> service.minutes("A", "B", stores(), 0));
        assertThrows(IllegalArgumentException.class, () -> service.minutes("A", "B", Map.of(), 60));
    }
    @Test void findsSlotWithTravelFromPrecedingStopAndChecksFollowingStop() {
        var previous = new DeliveryAssignment("p", "P", "A", "V", "W1", 1, 540, 570);
        var vehicle = new VehicleOffer("V", true, 9, List.of(new TimeSlot(540, 570)), List.of(previous));
        Order order = new Order(); order.setId("O"); order.setStoreId("B"); order.setQuantity(1);
        var choices = PlacementRules.candidates(order, List.of(vehicle), List.of(new WindowOffer("W2", "B", 540, 1080, List.of())), new PlanningOptions(30, 60.0), stores());
        assertEquals(682, choices.get(0).startMinute());
        var future = new DeliveryAssignment("f", "F", "A", "V", "W1", 1, 600, 630);
        vehicle = new VehicleOffer("V", true, 9, List.of(new TimeSlot(600, 630)), List.of(future));
        assertTrue(PlacementRules.candidates(order, List.of(vehicle), List.of(new WindowOffer("W2", "B", 540, 585, List.of())), new PlanningOptions(30, 60.0), stores()).isEmpty());
    }
    @Test void validatorRejectsInsufficientTravelEvenWithoutUnloadingOverlap() {
        var data = new InitializationData(); data.setStores(new ArrayList<>(stores().values()));
        List<Order> orders = new ArrayList<>(); List<TimeWindow> windows = new ArrayList<>();
        for (String id : List.of("A", "B")) {
            Order o = new Order(); o.setId(id); o.setStoreId(id); o.setQuantity(1); orders.add(o);
            TimeWindow w = new TimeWindow(); w.setId(id); w.setStoreId(id); w.setStart("00:00"); w.setEnd("24:00"); windows.add(w);
        }
        data.setOrders(orders); data.setTimeWindows(windows);
        Vehicle vehicle = new Vehicle(); vehicle.setId("V"); vehicle.setAvailable(true); vehicle.setCapacity(10); data.setVehicles(List.of(vehicle));
        var plan = PlanAssembler.assemble("P", List.of(OrderPlanningResult.assigned(new DeliveryAssignment("a", "A", "A", "V", "A", 1, 540, 570)),
                OrderPlanningResult.assigned(new DeliveryAssignment("b", "B", "B", "V", "B", 1, 570, 600))));
        assertTrue(new ConstraintValidationService().validate(plan, data, new PlanningOptions(30, 60.0)).violations().stream().anyMatch(v -> v.code() == ConstraintCode.TRAVEL_TIME));
    }
}
