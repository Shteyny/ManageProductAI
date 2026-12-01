package com.delivery.services.scheduling;

import com.delivery.communication.*;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.model.DeliveryPlan;
import com.delivery.domain.model.Order;
import com.delivery.dto.AgentRegistrationData;
import com.delivery.dto.scheduling.*;
import jade.core.AID;
import jade.core.Agent;
import jade.lang.acl.ACLMessage;
import java.util.*;
import java.util.function.Consumer;

/** Замена живых назначений через их владельцев; резервный план восстанавливается после безопасного отката. */
public class PlanApplicationService {
    private final Agent dispatcher;
    private final List<AgentRegistrationData> registry;
    private final MessageFactory messages = new MessageFactory();
    private final Map<String, AID> orders = new LinkedHashMap<>();

    public PlanApplicationService(Agent dispatcher, List<AgentRegistrationData> registry) {
        this.dispatcher = dispatcher; this.registry = List.copyOf(registry);
    }

    public void resetOrders(Runnable onReset, Consumer<String> failure) {
        orders.clear();
        loadOrders(registry.stream().filter(r -> AgentType.ORDER.name().equals(r.getAgentType())).iterator(),
                () -> resetLoaded(onReset, failure), failure);
    }

    public void replace(DeliveryPlan proposed, DeliveryPlan backup, PlanningOptions options,
                        Consumer<DeliveryPlan> applied, Consumer<String> restored, Consumer<String> fatal) {
        resetOrders(() -> apply(proposed, options, () -> applied.accept(proposed), diagnostic ->
                resetLoaded(() -> apply(backup, options, () -> restored.accept(diagnostic),
                        error -> fatal.accept("Не удалось восстановить исходный план: " + error)),
                        error -> fatal.accept("Не подтверждён сброс после отказа нового плана: " + error))), fatal);
    }

    private void loadOrders(Iterator<AgentRegistrationData> pending, Runnable loaded, Consumer<String> failure) {
        if (!pending.hasNext()) { loaded.run(); return; }
        AID receiver = new AID(pending.next().getLocalName(), AID.ISLOCALNAME);
        exchange(receiver, MessageTypes.GET_ORDER, Map.of(), MessageTypes.GET_ORDER, 3000, Order.class, order -> {
            if (order.getId() == null || orders.putIfAbsent(order.getId(), receiver) != null) {
                failure.accept("Не удалось однозначно определить владельцев заказов.");
                return;
            }
            loadOrders(pending, loaded, failure);
        }, failure);
    }

    private void resetLoaded(Runnable done, Consumer<String> failure) {
        resetNext(orders.values().iterator(), new ResetOrderRequest(UUID.randomUUID().toString()), done, failure);
    }

    private void resetNext(Iterator<AID> pending, ResetOrderRequest reset, Runnable done, Consumer<String> failure) {
        if (!pending.hasNext()) { done.run(); return; }
        exchange(pending.next(), MessageTypes.RESET_ORDER, reset, MessageTypes.RESET_ORDER, 8000,
                ResetOrderRequest.class, reply -> {
                    if (!reset.equals(reply)) { failure.accept("Неверный ключ подтверждения сброса."); return; }
                    resetNext(pending, reset, done, failure);
                }, failure);
    }

    private void apply(DeliveryPlan plan, PlanningOptions options, Runnable done, Consumer<String> failure) {
        Set<String> expected = new HashSet<>(orders.keySet());
        Set<String> actual = new HashSet<>();
        for (OrderPlanningResult result : plan.getResults()) {
            if (!actual.add(result.orderId())) { failure.accept("Повторный заказ в применяемом плане."); return; }
        }
        if (!expected.equals(actual)) { failure.accept("Состав заказов применяемого плана не совпадает с реестром."); return; }
        applyNext(plan.getResults().iterator(), options, done, failure);
    }

    private void applyNext(Iterator<OrderPlanningResult> pending, PlanningOptions options, Runnable done, Consumer<String> failure) {
        if (!pending.hasNext()) { done.run(); return; }
        OrderPlanningResult result = pending.next();
        exchange(orders.get(result.orderId()), MessageTypes.APPLY_ORDER_RESULT, new ApplyOrderRequest(result, options),
                MessageTypes.ORDER_RESULT, 40_000, OrderPlanningResult.class, reply -> {
                    if (!result.equals(reply)) { failure.accept("Агент не подтвердил предложенное назначение: " + result.orderId()); return; }
                    applyNext(pending, options, done, failure);
                }, failure);
    }

    private <T> void exchange(AID receiver, String type, Object payload, String expectedType, long timeout,
                              Class<T> responseType, Consumer<T> success, Consumer<String> failure) {
        dispatcher.addBehaviour(new AclRequestBehaviour(dispatcher, receiver, type, payload, timeout, reply -> {
            T response;
            try {
                if (reply.getPerformative() != ACLMessage.INFORM || !expectedType.equals(reply.getOntology())) {
                    String diagnostic;
                    try { diagnostic = messages.readContent(reply, ProtocolError.class).reason(); }
                    catch (IllegalArgumentException exception) { diagnostic = "Некорректный ответ " + type; }
                    failure.accept(diagnostic == null ? "Отказ " + type : diagnostic);
                    return;
                }
                response = messages.readContent(reply, responseType);
            } catch (IllegalArgumentException exception) { failure.accept(exception.getMessage()); return; }
            success.accept(response);
        }, failure));
    }
}
