package com.delivery.services.optimization;

import com.delivery.domain.model.*;
import com.delivery.dto.InitializationData;
import com.delivery.dto.optimization.*;
import com.delivery.dto.scheduling.*;
import com.delivery.services.scheduling.PlanAssembler;
import com.delivery.services.validation.ConstraintValidationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class OptimizationServiceTest {
    private record Fixture(InitializationData data, DeliveryPlan plan) {}
    private Fixture fixture() {
        Store store = new Store(); store.setId("S");
        Vehicle v1 = new Vehicle(); v1.setId("V1"); v1.setCapacity(10); v1.setAvailable(true);
        Vehicle v2 = new Vehicle(); v2.setId("V2"); v2.setCapacity(10); v2.setAvailable(true);
        TimeWindow window = new TimeWindow(); window.setId("TW"); window.setStoreId("S"); window.setStart("09:00"); window.setEnd("11:00");
        Order a = new Order(); a.setId("A"); a.setQuantity(5); a.setStoreId("S"); a.setPriority(1);
        Order b = new Order(); b.setId("B"); b.setQuantity(5); b.setStoreId("S"); b.setPriority(9);
        InitializationData data = new InitializationData();
        data.setOrders(List.of(a, b)); data.setVehicles(List.of(v1, v2)); data.setStores(List.of(store)); data.setTimeWindows(List.of(window));
        DeliveryPlan plan = PlanAssembler.assemble("plan", List.of(OrderPlanningResult.assigned(assignment("A", 540)),
                OrderPlanningResult.assigned(assignment("B", 570))));
        return new Fixture(data, plan);
    }

    private DeliveryAssignment assignment(String id, int start) {
        return new DeliveryAssignment("key-" + id, id, "S", "V1", "TW", 5, start, start + 30);
    }
    private OptimizationRequest request(Fixture f, OptimizationOptions options) {
        return new OptimizationRequest(f.plan(), f.data(), new PlanningOptions(30), options);
    }

    @Test void balancesLoadAndKeepsOriginalPlanUntouched() {
        Fixture f = fixture();
        OptimizationResult result = new OptimizationService().optimize(request(f, OptimizationOptions.defaults()));
        assertEquals(1.0, result.report().initialScore().objective(), 1e-9);
        assertEquals(0.05, result.report().finalScore().objective(), 1e-9);
        assertEquals(0, result.report().finalScore().l(), 1e-9);
        assertEquals(0.5, result.report().finalScore().r(), 1e-9);
        assertEquals(2, result.plan().getRoutes().size());
        assertTrue(new ConstraintValidationService().validate(result.plan(), f.data(), new PlanningOptions(30)).isValid());
        assertEquals(1, f.plan().getRoutes().size());
        assertTrue(f.plan().getResults().stream().allMatch(r -> r.assignment().vehicleId().equals("V1")));
        assertNull(f.plan().getValidationReport());
        assertFalse(result.report().applied()); // Поиск не меняет живые брони.
    }

    @Test void servingAdditionalOrderTakesPrecedenceOverNumericObjective() {
        Fixture f = fixture();
        f.data().getVehicles().get(1).setCapacity(2);
        f.plan().setResults(List.of(OrderPlanningResult.assigned(assignment("A", 540)), OrderPlanningResult.unplaced("B", "Не назначен")));
        f.plan().setRoutes(PlanAssembler.assemble("plan", f.plan().getResults()).getRoutes()); f.plan().setStatus("PARTIAL");
        OptimizationResult result = new OptimizationService().optimize(request(f, OptimizationOptions.defaults()));
        assertEquals(1, result.report().initialScore().unplacedOrders());
        assertEquals(10, result.report().initialScore().unplacedPriority());
        assertEquals(0, result.report().finalScore().unplacedOrders());
        assertTrue(result.report().finalScore().objective() > result.report().initialScore().objective());
        assertTrue(result.report().finalScore().compareTo(result.report().initialScore()) < 0);
        assertTrue(new PlanEvaluator().preservesAssignments(f.plan(), result.plan()));
    }

    @Test void leavesEqualOrWorseCandidatesUnaccepted() {
        Fixture f = fixture();
        OptimizationResult result = new OptimizationService().optimize(request(f, new OptimizationOptions(5, 100, 1000, 0, 0)));
        assertEquals(0, result.report().acceptedMoves());
        assertEquals(f.plan().getResults(), result.plan().getResults());
        assertEquals("LOCAL_MINIMUM", result.report().stopReason());
    }

    @Test void stopsAtCandidateIterationAndTimeLimits() {
        Fixture f = fixture();
        OptimizationResult limited = new OptimizationService().optimize(request(f, new OptimizationOptions(10, 1, 1000, 1, .1)));
        assertEquals("CANDIDATE_LIMIT", limited.report().stopReason());
        assertEquals(1, limited.report().candidatesEvaluated());
        OptimizationResult iterations = new OptimizationService().optimize(request(f, new OptimizationOptions(1, 500, 1000, 1, .1)));
        assertEquals("ITERATION_LIMIT", iterations.report().stopReason());
        AtomicLong clock = new AtomicLong();
        OptimizationResult time = new OptimizationService(() -> clock.getAndAdd(1_000_000))
                .optimize(request(f, new OptimizationOptions(10, 500, 1, 1, .1)));
        assertEquals("TIME_LIMIT", time.report().stopReason());
        assertEquals(0, time.report().candidatesEvaluated());
    }

    @Test void refusesInvalidBaselineAndInvalidOptions() {
        Fixture f = fixture(); f.data().getVehicles().get(0).setCapacity(9);
        assertThrows(IllegalArgumentException.class, () -> new OptimizationService().optimize(request(f, OptimizationOptions.defaults())));
        assertThrows(IllegalArgumentException.class, () -> new OptimizationOptions(0, 500, 1000, 1, .1));
        assertThrows(IllegalArgumentException.class, () -> new OptimizationOptions(1, 500, 1000, Double.NaN, .1));
        assertThrows(IllegalArgumentException.class, () -> new OptimizationOptions(1, 500, 1000, Double.MAX_VALUE, Double.MAX_VALUE));
    }

    @Test void roundTripsValidatedPlansAndOptimizationReportsThroughJson() throws Exception {
        Fixture f = fixture();
        f.plan().setValidationReport(new ConstraintValidationService().validate(f.plan(), f.data(), new PlanningOptions(30)));
        ObjectMapper mapper = new ObjectMapper();
        OptimizationRequest restored = mapper.readValue(mapper.writeValueAsString(request(f, OptimizationOptions.defaults())), OptimizationRequest.class);
        OptimizationResult result = new OptimizationService().optimize(restored);
        OptimizationResult response = mapper.readValue(mapper.writeValueAsString(result), OptimizationResult.class);
        assertEquals(result.report(), response.report());
        assertEquals(result.plan().getResults(), response.plan().getResults());
        assertTrue(response.plan().getValidationReport().isValid());
    }
}
