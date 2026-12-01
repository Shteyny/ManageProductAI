
package com.delivery.agents.base;

import com.delivery.domain.enums.AgentType;
import com.delivery.communication.AgentReadiness;
import com.delivery.communication.MessageFactory;
import com.delivery.communication.MessageTypes;
import com.delivery.communication.ProtocolError;
import jade.core.behaviours.CyclicBehaviour;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import com.delivery.infrastructure.jade.AgentDirectoryService;
import jade.core.AID;
import jade.core.Agent;
import jade.domain.FIPAException;

import java.util.List;

/**
 * Общая базовая точка для агентов системы доставки.
 *
 * Определяет единый жизненный цикл агентов
 * и предоставляет общие инфраструктурные операции.
 */
public abstract class AbstractDeliveryAgent extends Agent {

    private final AgentDirectoryService directoryService =
            new AgentDirectoryService();

    private boolean registeredInDirectory = false;
    private AgentType registeredType;
    private final MessageFactory messages = new MessageFactory();

    @Override
    protected void setup() {
        System.out.println("[JADE] Agent started: " + getLocalName());

        try {
            onStart();
            installProtocolHandler();

            System.out.println(
                    "[JADE] Agent initialized: " + getLocalName()
            );

        } catch (Exception exception) {
            System.err.println(
                    "[JADE] Initialization error in agent: " + getLocalName()
            );
            exception.printStackTrace();
            doDelete();
        }
    }

    /**
     * Получает обязательный аргумент, переданный при создании агента.
     *
     * @param expectedType ожидаемый класс аргумента
     * @param <T> тип аргумента
     * @return переданный объект
     */
    protected final <T> T getRequiredArgument(Class<T> expectedType) {
        Object[] arguments = getArguments();

        if (arguments == null || arguments.length == 0) {
            throw new IllegalArgumentException(
                    "Не переданы аргументы агенту: " + getLocalName()
            );
        }

        Object argument = arguments[0];

        if (!expectedType.isInstance(argument)) {
            throw new IllegalArgumentException(
                    "Агенту " + getLocalName()
                            + " передан неверный тип аргумента. Ожидался: "
                            + expectedType.getSimpleName()
            );
        }

        return expectedType.cast(argument);
    }

    protected final void registerInDirectory(AgentType type)
            throws FIPAException {
        directoryService.register(this, type);
        registeredInDirectory = true;
        registeredType = type;
    }

    protected final List<AID> findAgents(AgentType type)
            throws FIPAException {
        return directoryService.search(this, type);
    }

    private void installProtocolHandler() {
        addBehaviour(new CyclicBehaviour(this) {
            private final MessageTemplate template = MessageTemplate.and(
                    MessageTemplate.MatchProtocol(MessageTypes.PROTOCOL),
                    MessageTemplate.MatchPerformative(ACLMessage.REQUEST));

            @Override
            public void action() {
                ACLMessage request = receive(template);
                if (request == null) {
                    block();
                    return;
                }
                if (request.getSender() == null) {
                    return;
                }
                try {
                    if (request.getConversationId() == null || request.getConversationId().isBlank()
                            || request.getReplyWith() == null || request.getReplyWith().isBlank()) {
                        throw new IllegalArgumentException("Отсутствуют идентификаторы диалога/запроса.");
                    }
                    messages.readContent(request, com.fasterxml.jackson.databind.JsonNode.class);
                    if (!MessageTypes.READY_REQUEST.equals(request.getOntology())
                            && !MessageTypes.PING.equals(request.getOntology())) {
                        throw new IllegalArgumentException("Неизвестный тип запроса: " + request.getOntology());
                    }
                    if (!registeredInDirectory) {
                        send(messages.createReply(request, ACLMessage.REFUSE, MessageTypes.ERROR,
                                new ProtocolError("Агент не зарегистрирован в DF.")));
                        return;
                    }
                    String type = MessageTypes.READY_REQUEST.equals(request.getOntology())
                            ? MessageTypes.AGENT_READY : MessageTypes.PONG;
                    send(messages.createReply(request, ACLMessage.INFORM, type,
                            new AgentReadiness(registeredType, registeredType.getServiceType())));
                } catch (IllegalArgumentException exception) {
                    send(messages.createReply(request, ACLMessage.NOT_UNDERSTOOD, MessageTypes.ERROR,
                            new ProtocolError(exception.getMessage())));
                }
            }
        });
    }

    protected abstract void onStart() throws Exception;

    @Override
    protected void takeDown() {
        if (registeredInDirectory) {
            try {
                directoryService.deregister(this);
            } catch (FIPAException exception) {
                System.err.println(
                        "[DF] Failed to deregister agent: " + getLocalName()
                );
                exception.printStackTrace();
            }
        }

        System.out.println("[JADE] Agent stopped: " + getLocalName());
    }
}
