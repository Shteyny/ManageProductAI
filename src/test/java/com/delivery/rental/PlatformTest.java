package com.delivery.rental;

import com.delivery.agents.dispatcher.DispatcherAgent;
import com.delivery.rental.agents.RentalDispatcherAgent;
import com.delivery.services.scheduling.PlanningCommand;
import com.delivery.dto.InitializationData;
import com.fasterxml.jackson.databind.ObjectMapper;
import jade.core.ProfileImpl;
import jade.wrapper.AgentController;
import java.io.File;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlatformTest {
    @Test void scenariosAcrossContainers() throws Exception {
        var runtime = jade.core.Runtime.instance();
        runtime.setCloseVM(false);
        var profile = new ProfileImpl("127.0.0.1", 14991, null);
        profile.setParameter("nomtp", "true");
        var main = runtime.createMainContainer(profile);
        var remote = runtime.createAgentContainer(new ProfileImpl("127.0.0.1", 14991, null, false));
        try {
            remote.createNewAgent("rental-dispatcher", RentalDispatcherAgent.class.getName(), null).start();
            var ready = new CompletableFuture<Void>();
            var dispatcher = main.createNewAgent("dispatcher", DispatcherAgent.class.getName(), new Object[]{"interactive", ready});
            dispatcher.start();
            ready.get(10, TimeUnit.SECONDS);
            for (int i = 1; i <= 5; i++) {
                System.out.println("=== Scenario 0" + i + " ===");
                var data = new ObjectMapper().readValue(new File("data/input/scenarios/0" + i + ".json"), InitializationData.class);
                if (i == 2 || i == 3) {
                    var before = new ObjectMapper().convertValue(data, InitializationData.class);
                    if (i == 2) before.getVehicles().forEach(v -> v.setAvailable(true));
                    else before.getOrders().remove(1);
                    var ownPlan = submit(dispatcher, before, null);
                    assertTrue(ownPlan.plan().getUnassignedOrders().isEmpty());
                    assertTrue(ownPlan.data().getVehicles().stream().noneMatch(v -> v.rental != null));
                }
                var result = submit(dispatcher, data, null);
                if (i == 1) {
                    for (String name : new String[]{"store-S001", "vehicle-V0", "order-O0", "time-window-T0"}) {
                        assertNotNull(main.getAgent(name + "-run1"));
                    }
                }
                assertNull(result.optimization());
                var costs = new com.delivery.services.cost.DeliveryCostService();
                var cost = costs.calculate(result.plan(), result.data());
                assertEquals(i == 1 ? 3 : 1, cost.rentedCars());
                if (i == 1) {
                    assertEquals(44, cost.own().intValueExact());
                    assertEquals(4950, cost.rental().intValueExact());
                }
                String original = new ObjectMapper().writeValueAsString(result.plan());
                assertTrue(result.plan().getUnassignedOrders().isEmpty(), "scenario " + i);
                var cars = result.data().getVehicles().stream().filter(v -> v.rental != null).toList();
                assertEquals(i == 1 ? 3 : 1, cars.size());
                if (i == 4) assertEquals("north", cars.get(0).location);
                if (i == 5) assertEquals("REEFER", cars.get(0).category);
                var optimized = submit(dispatcher, result.data(), result.plan());
                assertNotNull(optimized.optimization());
                assertEquals(original, new ObjectMapper().writeValueAsString(result.plan()));
                assertNotSame(result.plan(), optimized.plan());
            }
            var impossible = new ObjectMapper().readValue(new File("data/input/scenarios/05.json"), InitializationData.class);
            impossible.getOrders().get(0).category = "NO_MATCH";
            var refused = submit(dispatcher, impossible, null);
            assertEquals(1, refused.plan().getUnassignedOrders().size());
            assertTrue(refused.plan().getRoutes().isEmpty());
        } finally {
            remote.kill();
            main.kill();
        }
    }

    private PlanningCommand.Result submit(AgentController dispatcher, InitializationData data,
                                          com.delivery.domain.model.DeliveryPlan baseline) throws Exception {
        var future = new CompletableFuture<PlanningCommand.Result>();
        dispatcher.putO2AObject(new PlanningCommand(data, baseline, future::complete), false);
        var result = future.get(20, TimeUnit.SECONDS);
        assertNull(result.error());
        return result;
    }
}
