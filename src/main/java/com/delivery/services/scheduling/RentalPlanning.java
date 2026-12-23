package com.delivery.services.scheduling;

import com.delivery.communication.MessageFactory;
import com.delivery.communication.rental.*;
import com.delivery.domain.model.*;
import com.delivery.dto.*;
import jade.core.*;
import jade.core.behaviours.WakerBehaviour;
import jade.lang.acl.ACLMessage;
import java.util.*;
import java.util.function.Consumer;
import static com.delivery.communication.rental.RentalProtocol.*;

public final class RentalPlanning {
    private final Agent agent;
    private final FleetPlanner planner = new FleetPlanner();
    private final Map<String, OrderAssignmentResult> agreed = new HashMap<>();
    private final Set<String> attempted = new HashSet<>();
    private final Map<String,AID> active = new HashMap<>();
    private final Set<String> releasing = new HashSet<>();
    private InitializationData data;
    private Consumer<DeliveryPlan> done;
    private String pending;
    private int discoveryRetries;
    private long start;
    private long end;

    public RentalPlanning(Agent agent) { this.agent = agent; }

    public void begin(InitializationData input, List<OrderAssignmentResult> existing, Consumer<DeliveryPlan> callback) {
        releaseAll();
        data = input;
        done = callback;
        data.setVehicles(new ArrayList<>(data.getVehicles().stream().filter(v -> v.rental == null).toList()));
        agreed.clear();
        for (var item : existing) {
            if (item.getStatus() == com.delivery.domain.enums.OrderStatus.ASSIGNED)
                agreed.put(item.getOrderId(), item);
        }
        attempted.clear();
        discoveryRetries = 0;
        start = System.currentTimeMillis();
        var times = data.getTimeWindows().stream().filter(t -> FleetPlanner.pickupBudget(t) > 0).toList();
        long seconds = times.stream().mapToInt(t -> java.time.LocalTime.parse(t.getEnd().trim()).toSecondOfDay()).max().orElse(0)
                - times.stream().mapToInt(t -> java.time.LocalTime.parse(t.getStart().trim()).toSecondOfDay()).min().orElse(0);
        end = start + Math.max(3600000L, seconds * 1000L);
        advance();
    }

    private void advance() {
        var assignments = planner.assign(data, agreed);
        var missing = assignments.stream().filter(a -> "Нет транспорта".equals(a.getReason()))
                .filter(a -> attempted.add(a.getOrderId())).findFirst();
        if (missing.isPresent()) {
            Order order = data.getOrders().stream().filter(o -> o.getId().equals(missing.get().getOrderId()))
                    .findFirst().orElseThrow();
            try {
                AID dispatcher = RentalProtocol.find(agent);
                if (dispatcher != null) {
                    String id = UUID.randomUUID().toString();
                    var request = new RentalRequest(id, start, end, order.getQuantity(), order.volume,
                            order.category, order.location,
                            FleetPlanner.pickupBudget(missing.get().getWindowStart(), missing.get().getWindowEnd()));
                    pending = id;
                    active.put(id, dispatcher);
                    RENTAL_REQUEST.send(agent, dispatcher, id, request);
                    agent.addBehaviour(new WakerBehaviour(agent, 8000) {
                        protected void onWake() {
                            if (id.equals(pending)) {
                                pending = null;
                                release(id);
                                advance();
                            }
                        }
                    });
                    return;
                }
                if (discoveryRetries++ < 10) {
                    attempted.remove(order.getId());
                    InitializationData current = data;
                    agent.addBehaviour(new WakerBehaviour(agent, 300) {
                        protected void onWake() {
                            if (data == current) advance();
                        }
                    });
                    return;
                }
                System.err.println("Rental dispatcher unavailable");
            } catch (Exception error) { System.err.println(error); }
        }
        var plan = new SchedulingService().createDraftPlan(assignments);
        for (Vehicle car : data.getVehicles()) {
            if (car.rental != null && plan.getRoutes().stream().noneMatch(r -> car.getId().equals(r.getVehicleId())))
                release(car.rental.contractId());
        }
        data.getVehicles().removeIf(v -> v.rental != null && !active.containsKey(v.rental.contractId()));
        done.accept(plan);
    }

    private final Set<String> alternatives = new HashSet<>();
    private Runnable bidsReady;
    private InitializationData auctionData;

    // Reserve competing offers only for the duration of the auction. Existing contracts
    // stay valid until all parties confirm their new assignments.
    public void requestAlternatives(DeliveryPlan plan, InitializationData input, Runnable ready) {
        auctionData = input;
        bidsReady = ready;
        // Retry transport discovery for orders that still have a delivery slot.
        var occupied = new HashSet<String>();
        for (var route : plan.getRoutes())
            for (var stop : route.getAssignments()) occupied.add(stop.getTimeWindowId());
        for (var pendingOrder : plan.getUnassignedOrders()) {
            var order = input.getOrders().stream().filter(o -> o.getId().equals(pendingOrder.getOrderId()))
                    .findFirst().orElseThrow();
            int budget = input.getTimeWindows().stream().filter(w -> !occupied.contains(w.getId()))
                    .filter(w -> w.getStoreId() == null || w.getStoreId().equals(order.getStoreId()))
                    .mapToInt(FleetPlanner::pickupBudget).max().orElse(0);
            if (budget <= 0 || end <= System.currentTimeMillis()) continue;
            try {
                var dispatcher = RentalProtocol.find(agent);
                if (dispatcher == null) break;
                String id = UUID.randomUUID().toString();
                var request = new RentalRequest(id, start, end, order.getQuantity(), order.volume,
                        order.category, order.location, budget);
                alternatives.add(id);
                active.put(id, dispatcher);
                RENTAL_REQUEST.send(agent, dispatcher, id, request);
            } catch (Exception ex) {
                System.err.println("Rental retry unavailable: " + ex);
            }
        }
        input.setVehicles(new ArrayList<>(input.getVehicles()));
        for (var route : plan.getRoutes()) {
            var current = input.getVehicles().stream().filter(v -> v.getId().equals(route.getVehicleId()))
                    .findFirst().orElseThrow();
            if (current.rental == null || route.getAssignments().isEmpty()) continue;
            var stops = route.getAssignments();
            var orders = input.getOrders().stream().filter(o -> stops.stream()
                    .anyMatch(s -> s.getOrderId().equals(o.getId()))).toList();
            try {
                AID dispatcher = active.get(current.rental.contractId());
                if (dispatcher == null) continue;
                String id = UUID.randomUUID().toString();
                var request = new RentalRequest(id, current.rental.start(), current.rental.end(),
                        stops.stream().mapToDouble(OrderAssignmentResult::getQuantity).sum(),
                        orders.stream().mapToDouble(o -> o.volume).sum(),
                        orders.stream().map(o -> o.category).filter(Objects::nonNull).findFirst().orElse(null),
                        orders.stream().map(o -> o.location).filter(Objects::nonNull).findFirst().orElse(null),
                        stops.stream().mapToInt(s -> FleetPlanner.pickupBudget(s.getWindowStart(), s.getWindowEnd()))
                                .min().orElse(0));
                alternatives.add(id);
                active.put(id, dispatcher);
                RENTAL_REQUEST.send(agent, dispatcher, id, request);
            } catch (RuntimeException ex) {
                System.err.println("Alternative unavailable: " + ex);
            }
        }
        if (alternatives.isEmpty()) finishBids();
        else agent.addBehaviour(new WakerBehaviour(agent, 7000) {
            protected void onWake() {
                if (bidsReady == ready) finishBids();
            }
        });
    }

    private void finishBids() {
        alternatives.forEach(this::release);
        alternatives.clear();
        Runnable callback = bidsReady;
        bidsReady = null;
        auctionData = null;
        callback.run();
    }

    public void retain(DeliveryPlan plan, InitializationData input) {
        input.getVehicles().removeIf(v -> {
            if (v.rental == null || plan.getRoutes().stream().anyMatch(r -> r.getVehicleId().equals(v.getId()))) return false;
            release(v.rental.contractId());
            return true;
        });
    }

    public void receive(ACLMessage message) {
        String id = message.getConversationId();
        if (!message.getSender().equals(active.get(id))) return;
        if (RENTAL_RELEASE_CONFIRMED.matches(message)) {
            releasing.remove(id);
            active.remove(id);
            return;
        }
        boolean alternative = alternatives.contains(id);
        if (!alternative && !id.equals(pending)) return;
        if (RENTAL_OFFER.matches(message)) {
            var offer = new MessageFactory().parsePayload(message, RentalOffer.class);
            if (!id.equals(offer.contractId())) return;
            Vehicle car = new Vehicle();
            car.setId("rent-" + offer.vehicleId());
            car.setCapacity(offer.capacity());
            car.category = offer.category();
            car.volume = offer.volume();
            car.location = offer.location();
            car.pickupMinutes = offer.pickupMinutes();
            car.rental = offer;
            car.setAvailable(true);
            var target = alternative ? auctionData : data;
            if (target.getVehicles().stream().anyMatch(v -> v.getId().equals(car.getId()))) release(id);
            else target.getVehicles().add(car);
            agent.addBehaviour(new WakerBehaviour(agent, Math.max(1, end - System.currentTimeMillis())) {
                protected void onWake() { release(id); }
            });
        } else if (RENTAL_REJECTED.matches(message)) active.remove(id);
        else return;
        if (alternatives.remove(id)) {
            if (alternatives.isEmpty()) finishBids();
        } else {
            pending = null;
            advance();
        }
    }

    private void release(String id) {
        if (active.containsKey(id) && releasing.add(id)) sendRelease(id, 3);
    }

    private void sendRelease(String id, int remaining) {
        AID dispatcher = active.get(id);
        if (dispatcher == null) return;
        if (remaining == 0) {
            active.remove(id);
            releasing.remove(id);
            System.err.println("Rental release acknowledgment timed out for " + id);
            return;
        }
        RENTAL_RELEASE_REQUEST.send(agent, dispatcher, id, id);
        agent.addBehaviour(new WakerBehaviour(agent, 1500) {
            protected void onWake() { sendRelease(id, remaining - 1); }
        });
    }

    public void releaseAll() {
        alternatives.clear();
        bidsReady = null;
        auctionData = null;
        data = null;
        pending = null;
        active.keySet().forEach(this::release);
    }
}
