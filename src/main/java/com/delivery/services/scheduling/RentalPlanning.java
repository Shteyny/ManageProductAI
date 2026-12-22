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

    public void receive(ACLMessage message) {
        String id = message.getConversationId();
        if (!message.getSender().equals(active.get(id))) return;
        if (RENTAL_RELEASE_CONFIRMED.matches(message)) {
            releasing.remove(id);
            active.remove(id);
            return;
        }
        if (!id.equals(pending)) return;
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
            data.getVehicles().add(car);
            agent.addBehaviour(new WakerBehaviour(agent, Math.max(1, end - System.currentTimeMillis())) {
                protected void onWake() { release(id); }
            });
        } else if (RENTAL_REJECTED.matches(message)) active.remove(id);
        else return;
        pending = null;
        advance();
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
        data = null;
        pending = null;
        active.keySet().forEach(this::release);
    }
}
