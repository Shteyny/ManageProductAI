package com.delivery.services.optimization;

import com.delivery.domain.enums.OrderStatus;
import com.delivery.domain.model.DeliveryPlan;
import com.delivery.domain.model.Order;
import com.delivery.domain.model.Route;
import com.delivery.domain.model.Store;
import com.delivery.domain.model.TimeWindow;
import com.delivery.domain.model.Vehicle;
import com.delivery.dto.InitializationData;
import com.delivery.dto.OptimizationResult;
import com.delivery.dto.OrderAssignmentResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OptimizationServiceTest {

    @Test
    void evaluatesAndOptimizesValidPlanWithoutViolations() {
        Store store = new Store();
        store.setId("S001");
        store.setName("Магазин №1");
        store.setLatitude(55.751244);
        store.setLongitude(37.618423);

        Order order = new Order();
        order.setId("O001");
        order.setStoreId("S001");
        order.setQuantity(15);
        order.setPriority(1);

        Vehicle vehicle = new Vehicle();
        vehicle.setId("V001");
        vehicle.setCapacity(100.0);
        vehicle.setCostPerKm(25.5);
        vehicle.setAvailable(true);

        TimeWindow tw = new TimeWindow();
        tw.setId("TW001");
        tw.setStoreId("S001");
        tw.setStart("09:00");
        tw.setEnd("12:00");

        InitializationData data = new InitializationData();
        data.setStores(List.of(store));
        data.setOrders(List.of(order));
        data.setVehicles(List.of(vehicle));
        data.setTimeWindows(List.of(tw));

        OrderAssignmentResult item = new OrderAssignmentResult();
        item.setOrderId("O001");
        item.setStoreId("S001");
        item.setQuantity(15);
        item.setPriority(1);
        item.setStatus(OrderStatus.ASSIGNED);
        item.setVehicleId("V001");
        item.setTimeWindowId("TW001");
        item.setWindowStart("09:00");
        item.setWindowEnd("12:00");

        Route route = new Route("ROUTE-V001", "V001");
        route.addAssignment(item);

        DeliveryPlan plan = new DeliveryPlan("PLAN-1", "VALIDATED");
        plan.addRoute(route);

        OptimizationService service = new OptimizationService();
        OptimizationResult result = service.optimizePlan(plan, data);

        assertNotNull(result);
        assertNotNull(result.getInitialScore());
        assertNotNull(result.getFinalScore());
        assertEquals("OPTIMIZED", result.getOptimizedPlan().getStatus());
        assertTrue(result.getFinalScore().getTotal() <= result.getInitialScore().getTotal());
        assertEquals(0.0, result.getFinalScore().getG(), 1e-6);

        Vehicle added = new Vehicle();
        added.setId("NEW");
        added.setAvailable(true);
        added.setCapacity(100);
        added.setCostPerKm(1);
        data.setVehicles(List.of(vehicle, added));
        var optimized = service.optimizePlan(plan, data).getOptimizedPlan().getRoutes().get(0);
        assertEquals("NEW", optimized.getVehicleId());
        assertEquals("NEW", optimized.getAssignments().get(0).getVehicleId());
        assertEquals("V001", route.getVehicleId());
    }
}
