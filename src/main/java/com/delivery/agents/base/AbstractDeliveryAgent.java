package com.delivery.agents.base;

import com.delivery.communication.MessageFactory;
import com.delivery.communication.MessageTypes;
import com.delivery.domain.enums.AgentType;
import com.delivery.dto.AgentReadyPayload;
import com.delivery.infrastructure.jade.AgentDirectoryService;
import jade.core.AID;
import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.domain.FIPAException;
import jade.lang.acl.ACLMessage;

import java.util.List;
import com.delivery.dto.OptimizationRequest;
import com.delivery.services.optimization.RouteAuction;
import static com.delivery.services.optimization.RouteAuction.*;

/**
 * Общая базовая точка для агентов системы доставки.
 *
 * Определяет единый жизненный цикл агентов,
 * работу с DF и базовый приём/отправку ACL-сообщений.
 */
public abstract class AbstractDeliveryAgent extends Agent {

    private final AgentDirectoryService directoryService =
            new AgentDirectoryService();

    private final MessageFactory messageFactory =
            new MessageFactory();

    private boolean registeredInDirectory = false;

    @Override
    protected void setup() {
        System.out.println("[JADE] Agent started: " + getLocalName());

        addBehaviour(new CyclicBehaviour(this) {
            @Override
            public void action() {
                ACLMessage message = receive();
                if (message != null) {
                    try {
                        if (!negotiate(message)) handleAclMessage(message);
                    } catch (Exception exception) {
                        System.err.println(
                                "[ACL] Error handling message in agent "
                                        + getLocalName()
                                        + " from "
                                        + (message.getSender() != null
                                        ? message.getSender().getLocalName() : "unknown")
                        );
                        exception.printStackTrace();
                        if (message.getPerformative() == ACLMessage.REQUEST) {
                            ACLMessage failure = messageFactory.createReply(
                                    message,
                                    ACLMessage.FAILURE,
                                    exception.getMessage()
                            );
                            send(failure);
                        }
                    }
                } else {
                    block();
                }
            }
        });

        try {
            onStart();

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
     * Переопределяется наследниками для обработки входящих ACL-сообщений.
     */
    protected void handleAclMessage(ACLMessage message) {
        System.out.println(
                "[ACL] " + getLocalName()
                        + " received performative=" + ACLMessage.getPerformative(message.getPerformative())
                        + ", protocol=" + message.getProtocol()
                        + ", from=" + (message.getSender() != null ? message.getSender().getLocalName() : "null")
        );
    }

    /**
     * Уведомляет диспетчера о готовности агента после регистрации в DF.
     */
    protected final void notifyDispatcherReady(AgentType type) {
        try {
            List<AID> dispatchers = findAgents(AgentType.DISPATCHER);
            if (dispatchers.isEmpty()) {
                System.err.println(
                        "[ACL] Dispatcher not found in DF for agent: " + getLocalName()
                );
                return;
            }

            AgentReadyPayload payload = new AgentReadyPayload(
                    getLocalName(),
                    type != null ? type.name() : null
            );

            for (AID dispatcher : dispatchers) {
                ACLMessage readyMsg = messageFactory.createInform(
                        dispatcher,
                        MessageTypes.AGENT_READY,
                        payload
                );
                send(readyMsg);
            }

            System.out.println(
                    "[ACL] Sent AGENT_READY from " + getLocalName()
            );
        } catch (FIPAException exception) {
            System.err.println(
                    "[ACL] Failed to search dispatcher in DF for agent: " + getLocalName()
            );
            exception.printStackTrace();
        }
    }

    protected final MessageFactory getMessageFactory() {
        return messageFactory;
    }

    /**
     * Получает обязательный аргумент, переданный при создании агента.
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
    }

    protected final String datasetSuffix() {
        Object[] args = getArguments();
        return args != null && args.length > 1 && args[1] instanceof String suffix ? suffix : "";
    }

    protected final List<AID> findAgents(AgentType type)
            throws FIPAException {
        List<AID> found = directoryService.search(this, type);
        String suffix = datasetSuffix();
        if (suffix.isEmpty() || type == AgentType.DISPATCHER) return found;
        return found.stream().filter(a -> a.getLocalName().endsWith(suffix)).toList();
    }

    private String preparedId;
    private Runnable preparedChange;

    protected Offer bid(RouteAuction auction) { return null; }
    protected Runnable prepare(Manifest manifest) { return null; }

    private boolean negotiate(ACLMessage message) {
        if (!new AID("optimizer-main", AID.ISLOCALNAME).equals(message.getSender())) return false;
        String protocol = message.getProtocol();
        String id = message.getConversationId();
        if (BID.equals(protocol)) {
            if (message.getPerformative() == ACLMessage.CFP) {
                var input = messageFactory.parsePayload(message, OptimizationRequest.class);
                Offer offer = bid(new RouteAuction(input));
                send(messageFactory.createReply(message, offer == null ? ACLMessage.REFUSE : ACLMessage.PROPOSE,
                        offer == null ? "No feasible improvement" : offer));
            }
            return true;
        }
        if (PREPARE.equals(protocol) && message.getPerformative() == ACLMessage.REQUEST) {
            preparedChange = prepare(messageFactory.parsePayload(message, Manifest.class));
            preparedId = id;
            send(messageFactory.createReply(message, preparedChange == null ? ACLMessage.REFUSE : ACLMessage.AGREE,
                    getLocalName()));
            return true;
        }
        if (id != null && id.equals(preparedId) && (COMMIT.equals(protocol) || CANCEL.equals(protocol))) {
            if (COMMIT.equals(protocol) && preparedChange != null) {
                preparedChange.run();
                send(messageFactory.createReply(message, ACLMessage.CONFIRM, getLocalName()));
            }
            preparedChange = null;
            preparedId = null;
            return true;
        }
        return false;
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