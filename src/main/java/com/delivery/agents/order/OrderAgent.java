package com.delivery.agents.order;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.communication.*;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.enums.OrderStatus;
import com.delivery.domain.model.DeliveryAssignment;
import com.delivery.domain.model.Order;
import com.delivery.domain.model.Store;
import com.delivery.dto.scheduling.*;
import com.delivery.services.scheduling.PlacementRules;
import jade.core.AID;
import jade.lang.acl.ACLMessage;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Владелец заказа: ищет ресурсы в DF, согласует назначение и откатывает неудачные брони. */
public class OrderAgent extends AbstractDeliveryAgent {
    private static final long RPC_MILLIS = 2_000;
    private Order order;
    private OrderStatus status = OrderStatus.NEW;
    private OrderPlanningResult result;
    private PlanningOptions plannedOptions;

    @Override protected void onStart() throws Exception {
        order = getRequiredArgument(Order.class);
        registerInDirectory(AgentType.ORDER);
    }

    @Override protected boolean handleRequest(ACLMessage request) throws Exception {
        switch (request.getOntology()) {
            case MessageTypes.GET_ORDER -> inform(request, request.getOntology(), order);
            case MessageTypes.SCHEDULE_ORDER -> {
                PlanningOptions options = messages.readContent(request, PlanningOptions.class);
                if (status == OrderStatus.PLANNING || status == OrderStatus.FAILED) {
                    throw new RequestRefusedException("Заказ занят или требует восстановления после ошибки.");
                }
                if (result != null) {
                    if (!options.equals(plannedOptions)) {
                        throw new RequestRefusedException("Заказ уже обработан с другими параметрами планирования.");
                    }
                    inform(request, MessageTypes.ORDER_RESULT, result);
                } else {
                    Planner planner = new Planner(request, options);
                    // Поиск DF выполняется до смены состояния: ошибка не оставляет заказ в PLANNING.
                    planner.discover();
                    status = OrderStatus.PLANNING;
                    plannedOptions = options;
                    planner.probeNext();
                }
            }
            default -> { return false; }
        }
        return true;
    }

    public Order getOrder() { return order; }
    public OrderStatus getStatus() { return status; }

    private record Probe(AID aid, AgentType type) {}

    private final class Planner {
        private final ACLMessage original;
        private final PlanningOptions options;
        private final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        private final Deque<Probe> probes = new ArrayDeque<>();
        private final Map<String, AID> vehicleAgents = new HashMap<>();
        private final Map<String, AID> windowAgents = new HashMap<>();
        private final List<VehicleOffer> vehicles = new ArrayList<>();
        private final List<WindowOffer> windows = new ArrayList<>();
        private AID storeAgent;
        private Iterator<DeliveryAssignment> candidates;
        private DeliveryAssignment candidate;
        private String reason = "Нет доступного автомобиля или свободного окна для магазина.";

        private Planner(ACLMessage original, PlanningOptions options) {
            this.original = original;
            this.options = options;
        }

        private void discover() throws Exception {
            for (AgentType type : List.of(AgentType.VEHICLE, AgentType.TIME_WINDOW, AgentType.STORE)) {
                for (AID aid : findAgents(type).stream().sorted(Comparator.comparing(AID::getName)).toList()) {
                    probes.add(new Probe(aid, type));
                }
            }
        }

        private long remaining() {
            return Math.max(0, TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()));
        }

        private void probeNext() {
            if (remaining() == 0) {
                finishUnplaced("Истёк лимит времени планирования заказа.");
                return;
            }
            if (probes.isEmpty()) {
                if (storeAgent == null) {
                    finishUnplaced("Агент магазина " + order.getStoreId() + " не найден или недоступен.");
                    return;
                }
                try {
                    candidates = PlacementRules.candidates(order, vehicles, windows, options.serviceMinutes()).iterator();
                    tryNext();
                } catch (IllegalArgumentException exception) {
                    finishUnplaced(exception.getMessage());
                }
                return;
            }
            Probe probe = probes.removeFirst();
            switch (probe.type()) {
                case VEHICLE -> ask(probe.aid(), MessageTypes.FIND_VEHICLE, Map.of(), VehicleOffer.class,
                        offer -> {
                            vehicleAgents.put(offer.vehicleId(), probe.aid());
                            vehicles.add(offer);
                            probeNext();
                        }, this::skipProbe);
                case TIME_WINDOW -> ask(probe.aid(), MessageTypes.FIND_TIME_WINDOW, Map.of(), WindowOffer.class,
                        offer -> {
                            windowAgents.put(offer.timeWindowId(), probe.aid());
                            windows.add(offer);
                            probeNext();
                        }, this::skipProbe);
                case STORE -> ask(probe.aid(), MessageTypes.FIND_STORE, Map.of(), Store.class,
                        store -> {
                            if (Objects.equals(order.getStoreId(), store.getId())) storeAgent = probe.aid();
                            probeNext();
                        }, this::skipProbe);
                default -> throw new IllegalStateException("Неверный тип ресурса.");
            }
        }

        private void skipProbe(String diagnostic) {
            reason = diagnostic;
            probeNext();
        }

        private void tryNext() {
            if (remaining() == 0 || !candidates.hasNext()) {
                finishUnplaced(remaining() == 0 ? "Истёк лимит времени планирования заказа." : reason);
                return;
            }
            candidate = candidates.next();
            acknowledge(storeAgent, MessageTypes.VALIDATE_PLACEMENT, candidate,
                    () -> acknowledge(vehicleAgents.get(candidate.vehicleId()), MessageTypes.RESERVE_VEHICLE,
                            candidate, this::reserveWindow, this::rollback),
                    diagnostic -> { reason = diagnostic; tryNext(); });
        }

        private void reserveWindow() {
            acknowledge(windowAgents.get(candidate.timeWindowId()), MessageTypes.RESERVE_TIME_WINDOW,
                    candidate, this::confirmVehicle, this::rollback);
        }

        private void confirmVehicle() {
            acknowledge(vehicleAgents.get(candidate.vehicleId()), MessageTypes.CONFIRM_RESERVATION,
                    new ReservationKey(candidate.reservationId()), this::confirmWindow, this::rollback);
        }

        private void confirmWindow() {
            acknowledge(windowAgents.get(candidate.timeWindowId()), MessageTypes.CONFIRM_RESERVATION,
                    new ReservationKey(candidate.reservationId()), () -> {
                        result = OrderPlanningResult.assigned(candidate);
                        status = OrderStatus.ASSIGNED;
                        inform(original, MessageTypes.ORDER_RESULT, result);
                    }, this::rollback);
        }

        private void acknowledge(AID receiver, String type, Object payload, Runnable success, Consumer<String> failure) {
            ask(receiver, type, payload, ReservationKey.class, key -> {
                if (!candidate.reservationId().equals(key.reservationId())) {
                    failure.accept("Неверный идентификатор брони в ответе " + receiver.getLocalName());
                } else {
                    success.run();
                }
            }, failure);
        }

        private void rollback(String diagnostic) {
            reason = diagnostic;
            // Освобождаем оба ресурса даже при потерянном ответе RESERVE/CONFIRM.
            release(vehicleAgents.get(candidate.vehicleId()), vehicleError ->
                    release(windowAgents.get(candidate.timeWindowId()), windowError -> {
                        if (vehicleError != null || windowError != null) {
                            status = OrderStatus.FAILED;
                            send(messages.createReply(original, ACLMessage.FAILURE, MessageTypes.ERROR,
                                    new ProtocolError("Не подтверждён откат бронирования: "
                                            + vehicleError + "; " + windowError)));
                        } else {
                            tryNext();
                        }
                    }));
        }

        private void release(AID receiver, Consumer<String> completed) {
            exchange(receiver, MessageTypes.RELEASE_RESERVATION, new ReservationKey(candidate.reservationId()),
                    ReservationKey.class, RPC_MILLIS, key -> completed.accept(
                            candidate.reservationId().equals(key.reservationId()) ? null : "Неверный ответ на отмену"),
                    completed);
        }

        private <T> void ask(AID receiver, String type, Object payload, Class<T> responseType,
                             Consumer<T> success, Consumer<String> failure) {
            long timeout = Math.min(RPC_MILLIS, remaining());
            if (timeout <= 0) {
                failure.accept("Истёк лимит времени планирования заказа.");
                return;
            }
            exchange(receiver, type, payload, responseType, timeout, success, failure);
        }

        private <T> void exchange(AID receiver, String type, Object payload, Class<T> responseType,
                                  long timeout, Consumer<T> success, Consumer<String> failure) {
            addBehaviour(new AclRequestBehaviour(OrderAgent.this, receiver, type, payload, timeout, reply -> {
                if (reply.getPerformative() != ACLMessage.INFORM || !type.equals(reply.getOntology())) {
                    String diagnostic;
                    try { diagnostic = messages.readContent(reply, ProtocolError.class).reason(); }
                    catch (IllegalArgumentException exception) { diagnostic = "Некорректный ответ " + type; }
                    failure.accept(diagnostic == null ? "Отказ " + type : diagnostic);
                    return;
                }
                T response;
                try { response = messages.readContent(reply, responseType); }
                catch (IllegalArgumentException exception) { failure.accept(exception.getMessage()); return; }
                success.accept(response);
            }, failure));
        }

        private void finishUnplaced(String diagnostic) {
            result = OrderPlanningResult.unplaced(order.getId(), diagnostic);
            status = OrderStatus.UNPLACED;
            inform(original, MessageTypes.ORDER_RESULT, result);
        }
    }
}
