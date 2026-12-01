package com.delivery.services.scheduling;

import com.delivery.communication.*;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.enums.OrderStatus;
import com.delivery.domain.model.*;
import com.delivery.dto.AgentRegistrationData;
import com.delivery.dto.scheduling.OrderPlanningResult;
import com.delivery.dto.scheduling.PlanningOptions;
import jade.core.AID;
import jade.core.Agent;
import jade.lang.acl.ACLMessage;

import java.util.*;
import java.util.function.Consumer;

/** Диспетчер обрабатывает заказы последовательно: приоритет по убыванию, затем ID. */
public class SchedulingService {
    private record Target(AID aid, Order order) {}
    private final Agent dispatcher;
    private final List<AgentRegistrationData> registry;
    private final MessageFactory messages = new MessageFactory();
    private final DeliveryPlan plan = new DeliveryPlan();
    private final List<Target> orders = new ArrayList<>();
    private final List<OrderPlanningResult> results = new ArrayList<>();
    private final Set<String> orderIds = new HashSet<>();
    private PlanningOptions options;
    private Consumer<DeliveryPlan> onReady;
    private Consumer<String> onFailure;
    private Iterator<AgentRegistrationData> pendingMetadata;
    private Iterator<Target> pendingOrders;

    public SchedulingService(Agent dispatcher, List<AgentRegistrationData> registry) {
        this.dispatcher = dispatcher;
        this.registry = List.copyOf(registry);
        plan.setId(UUID.randomUUID().toString());
        plan.setStatus("PLANNING");
    }

    public void createDraftPlan(PlanningOptions options, Consumer<DeliveryPlan> onReady, Consumer<String> onFailure) {
        this.options = options;
        this.onReady = onReady;
        this.onFailure = onFailure;
        pendingMetadata = registry.stream().filter(r -> AgentType.ORDER.name().equals(r.getAgentType())).iterator();
        loadNextOrder();
    }

    private void loadNextOrder() {
        if (!pendingMetadata.hasNext()) {
            orders.sort(Comparator.comparingInt((Target target) -> target.order().getPriority()).reversed()
                    .thenComparing(target -> target.order().getId()));
            pendingOrders = orders.iterator();
            scheduleNext();
            return;
        }
        AgentRegistrationData registration = pendingMetadata.next();
        AID aid = new AID(registration.getLocalName(), AID.ISLOCALNAME);
        dispatcher.addBehaviour(new AclRequestBehaviour(dispatcher, aid, MessageTypes.GET_ORDER, Map.of(), 3_000,
                reply -> {
                    Order order;
                    try {
                        requireReply(reply, MessageTypes.GET_ORDER);
                        order = messages.readContent(reply, Order.class);
                        if (order.getId() == null || order.getId().isBlank() || !orderIds.add(order.getId())) {
                            throw new IllegalArgumentException("Пустой или повторяющийся ID заказа.");
                        }
                    } catch (IllegalArgumentException exception) { fail(exception.getMessage()); return; }
                    orders.add(new Target(aid, order));
                    loadNextOrder();
                }, this::fail));
    }

    private void scheduleNext() {
        if (!pendingOrders.hasNext()) {
            long assigned = results.stream().filter(r -> r.status() == OrderStatus.ASSIGNED).count();
            plan.setStatus(assigned == results.size() ? "DRAFT" : assigned == 0 ? "UNPLACED" : "PARTIAL");
            onReady.accept(plan);
            return;
        }
        Target target = pendingOrders.next();
        dispatcher.addBehaviour(new AclRequestBehaviour(dispatcher, target.aid(), MessageTypes.SCHEDULE_ORDER,
                options, 40_000, reply -> {
                    OrderPlanningResult result;
                    try {
                        requireReply(reply, MessageTypes.ORDER_RESULT);
                        result = messages.readContent(reply, OrderPlanningResult.class);
                        if (!target.order().getId().equals(result.orderId())) {
                            throw new IllegalArgumentException("Ответ относится к другому заказу.");
                        }
                        if (result.assignment() != null && (!Objects.equals(target.order().getStoreId(), result.assignment().storeId())
                                || target.order().getQuantity() != result.assignment().quantity())) {
                            throw new IllegalArgumentException("Назначение не соответствует исходному заказу.");
                        }
                    } catch (IllegalArgumentException exception) { fail(exception.getMessage()); return; }
                    results.add(result);
                    plan.setResults(results);
                    plan.setRoutes(buildRoutes(results));
                    scheduleNext();
                }, this::fail));
    }

    private void requireReply(ACLMessage reply, String type) {
        if (reply.getPerformative() != ACLMessage.INFORM || !type.equals(reply.getOntology())) {
            String reason;
            try { reason = messages.readContent(reply, ProtocolError.class).reason(); }
            catch (IllegalArgumentException exception) { reason = "Некорректный ACL-ответ."; }
            throw new IllegalArgumentException(reason == null ? "Агент не завершил планирование." : reason);
        }
    }

    private List<Route> buildRoutes(List<OrderPlanningResult> results) {
        Map<String, List<DeliveryAssignment>> byVehicle = new TreeMap<>();
        for (OrderPlanningResult result : results) {
            if (result.status() == OrderStatus.ASSIGNED) {
                byVehicle.computeIfAbsent(result.assignment().vehicleId(), ignored -> new ArrayList<>()).add(result.assignment());
            }
        }
        List<Route> routes = new ArrayList<>();
        byVehicle.forEach((vehicleId, assignments) -> {
            assignments.sort(Comparator.comparingInt(DeliveryAssignment::startMinute).thenComparing(DeliveryAssignment::orderId));
            List<RouteStop> stops = new ArrayList<>();
            for (DeliveryAssignment assignment : assignments) stops.add(new RouteStop(stops.size() + 1, assignment));
            Route route = new Route();
            route.setId(plan.getId() + "-" + vehicleId);
            route.setVehicleId(vehicleId);
            route.setStops(stops);
            routes.add(route);
        });
        return routes;
    }

    private void fail(String reason) {
        plan.setStatus("FAILED");
        onFailure.accept(reason);
    }

    public DeliveryPlan getCurrentPlan() { return plan; }
}
