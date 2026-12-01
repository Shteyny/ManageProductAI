package com.delivery.communication;

import com.delivery.domain.enums.AgentType;
import com.delivery.dto.AgentRegistrationData;
import jade.core.AID;
import jade.core.Agent;
import jade.core.behaviours.Behaviour;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Барьер запуска: все ожидаемые агенты должны подтвердить готовность в срок. */
public class AgentReadinessBehaviour extends Behaviour {
    private record Pending(AID receiver, AgentType type, ACLMessage request) {}

    private final List<AgentRegistrationData> expected;
    private final long timeoutMillis;
    private final Runnable onReady;
    private final Consumer<String> onFailure;
    private final MessageFactory messages = new MessageFactory();
    private final Map<String, Pending> pending = new LinkedHashMap<>();
    private final MessageTemplate template = MessageTemplate.and(
            MessageTemplate.MatchProtocol(MessageTypes.PROTOCOL),
            MessageTemplate.not(MessageTemplate.MatchPerformative(ACLMessage.REQUEST)));
    private long deadline;
    private boolean finished;

    public AgentReadinessBehaviour(Agent agent, List<AgentRegistrationData> expected,
                                   long timeoutMillis, Runnable onReady, Consumer<String> onFailure) {
        super(agent);
        if (timeoutMillis <= 0) {
            throw new IllegalArgumentException("Тайм-аут готовности должен быть положительным.");
        }
        this.expected = List.copyOf(expected);
        this.timeoutMillis = timeoutMillis;
        this.onReady = onReady;
        this.onFailure = onFailure;
    }

    @Override
    public void onStart() {
        deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        try {
            for (AgentRegistrationData registration : expected) {
                AgentType type = AgentType.valueOf(registration.getAgentType());
                AID receiver = new AID(registration.getLocalName(), AID.ISLOCALNAME);
                ACLMessage request = messages.createRequest(receiver, MessageTypes.READY_REQUEST,
                        Map.of(), timeoutMillis);
                pending.put(request.getReplyWith(), new Pending(receiver, type, request));
                myAgent.send(request);
            }
        } catch (IllegalArgumentException exception) {
            fail("Некорректный реестр агентов: " + exception.getMessage());
        }
    }

    @Override
    public void action() {
        if (finished) {
            return;
        }
        if (pending.isEmpty()) {
            finished = true;
            onReady.run();
            return;
        }
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) {
            fail("Тайм-аут готовности: " + pending.values().stream()
                    .map(p -> p.receiver().getLocalName()).toList());
            return;
        }
        ACLMessage reply = myAgent.receive(template);
        if (reply == null) {
            block(Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
            return;
        }
        Pending item = pending.get(reply.getInReplyTo());
        // Чужие, повторные и устаревшие ответы не подтверждают готовность.
        if (item == null || !item.receiver().equals(reply.getSender())
                || !item.request().getConversationId().equals(reply.getConversationId())) {
            return;
        }
        if (reply.getPerformative() != ACLMessage.INFORM) {
            fail("Агент " + item.receiver().getLocalName() + " отклонил запрос: "
                    + ACLMessage.getPerformative(reply.getPerformative()));
            return;
        }
        try {
            AgentReadiness readiness = messages.readContent(reply, AgentReadiness.class);
            if (!MessageTypes.AGENT_READY.equals(reply.getOntology())
                    || readiness.agentType() != item.type()
                    || !item.type().getServiceType().equals(readiness.serviceType())) {
                throw new IllegalArgumentException("Тип агента/сервиса не совпадает с реестром.");
            }
            pending.remove(reply.getInReplyTo());
            System.out.println("[Dispatcher] Готовность подтверждена: " + item.receiver().getLocalName());
        } catch (IllegalArgumentException exception) {
            fail("Некорректный ответ " + item.receiver().getLocalName() + ": " + exception.getMessage());
        }
    }

    private void fail(String reason) {
        finished = true;
        onFailure.accept(reason);
    }

    @Override
    public boolean done() {
        return finished;
    }
}
