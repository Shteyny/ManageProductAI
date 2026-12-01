package com.delivery.communication;

import com.delivery.agents.dispatcher.DispatcherAgent;
import com.delivery.agents.vehicle.VehicleAgent;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.model.Vehicle;
import com.delivery.dto.AgentRegistrationData;
import com.delivery.infrastructure.jade.AgentDirectoryService;
import jade.core.AID;
import jade.core.Agent;
import jade.core.Profile;
import jade.core.ProfileImpl;
import jade.core.Runtime;
import jade.core.behaviours.Behaviour;
import jade.core.behaviours.CyclicBehaviour;
import jade.wrapper.AgentContainer;
import jade.lang.acl.ACLMessage;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.ServerSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Настоящий JADE-контейнер, реальные ACL-очереди и DF; без подмены транспорта. */
class AclIntegrationTest {
    private static AgentContainer container;
    private final List<String> agents = new ArrayList<>();
    private static final MessageFactory MESSAGES = new MessageFactory();

    @BeforeAll
    static void startPlatform() throws Exception {
        Runtime.instance().setCloseVM(false);
        int port;
        try (ServerSocket socket = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            port = socket.getLocalPort();
        }
        ProfileImpl profile = new ProfileImpl("127.0.0.1", port, "acl-test-" + UUID.randomUUID());
        profile.setParameter(Profile.LOCAL_HOST, "127.0.0.1");
        profile.setParameter(Profile.LOCAL_PORT, Integer.toString(port));
        profile.setParameter(Profile.GUI, "false");
        profile.setParameter(Profile.NO_MTP, "true");
        container = Runtime.instance().createMainContainer(profile);
        assertNotNull(container);
    }

    @AfterEach
    void stopAgents() throws Exception {
        for (String name : agents) {
            try {
                container.getAgent(name).kill();
            } catch (jade.wrapper.ControllerException ignored) {
                // Одноразовые клиенты могли уже завершиться.
            }
            // kill() асинхронен: ждём удаления до следующего теста/остановки контейнера.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (true) {
                try {
                    container.getAgent(name);
                } catch (jade.wrapper.ControllerException removed) {
                    break;
                }
                assertTrue(System.nanoTime() < deadline, "Агент не завершился: " + name);
                Thread.sleep(10);
            }
        }
    }

    @AfterAll
    static void stopPlatform() throws Exception {
        if (container != null) {
            container.kill();
        }
        Runtime.instance().shutDown();
    }

    @Test
    void dispatcherWaitsForAllFiveRealAgentsAndTheyAreDiscoverable() throws Exception {
        CompletableFuture<Integer> ready = new CompletableFuture<>();
        for (String name : List.of("store-S001", "order-O001", "vehicle-V001", "time-window-TW001", "optimizer-main")) {
            agents.add(name);
        }
        start("dispatcher", ObservedDispatcher.class, ready);
        assertEquals(5, ready.get(15, TimeUnit.SECONDS));

        CompletableFuture<List<Integer>> discovered = new CompletableFuture<>();
        start(unique(), DirectoryProbe.class, discovered);
        assertEquals(List.of(1, 1, 1, 1, 1), discovered.get(5, TimeUnit.SECONDS));
    }

    @ParameterizedTest
    @ValueSource(strings = {"silent", "refuse", "failure", "malformed", "wrong-type", "wrong-correlation", "wrong-conversation"})
    void readinessFailuresKeepPlanningClosed(String mode) throws Exception {
        String target = unique();
        start(target, FaultAgent.class, mode);
        CompletableFuture<String> result = barrier(List.of(registration(target)), 700);
        String reason = result.get(5, TimeUnit.SECONDS);
        assertNotEquals("READY", reason);
        if (List.of("silent", "wrong-correlation", "wrong-conversation").contains(mode)) {
            assertTrue(reason.contains("Тайм-аут"), reason);
        } else {
            assertTrue(reason.contains("отклонил") || reason.contains("Некорректный ответ"), reason);
        }
    }

    @Test
    void duplicateRepliesCannotReplaceAnotherAgentsReadiness() throws Exception {
        String responder = unique();
        String silent = unique();
        start(responder, FaultAgent.class, "duplicate");
        start(silent, FaultAgent.class, "silent");
        String reason = barrier(List.of(registration(responder), registration(silent)), 700)
                .get(5, TimeUnit.SECONDS);
        assertTrue(reason.contains("Тайм-аут"), reason);
        assertTrue(reason.contains(silent), reason);
        assertFalse(reason.contains(responder), reason);
    }

    @Test
    void unknownSenderCannotConfirmAnotherAgentsReadiness() throws Exception {
        String target = unique();
        start(target, FaultAgent.class, "wrong-sender");
        String reason = barrier(List.of(registration(target)), 700).get(5, TimeUnit.SECONDS);
        assertTrue(reason.contains("Тайм-аут"), reason);
    }

    @Test
    void workerAnswersPingAndRejectsBadRequestsWithoutStopping() throws Exception {
        String target = unique();
        Vehicle vehicle = new Vehicle();
        vehicle.setId("V-test");
        start(target, VehicleAgent.class, vehicle);
        assertEquals("READY", barrier(List.of(registration(target)), 3000).get(5, TimeUnit.SECONDS));
        ACLMessage pong = request(target, MessageTypes.PING, message -> {});
        assertEquals(ACLMessage.INFORM, pong.getPerformative());
        assertEquals(MessageTypes.PONG, pong.getOntology());
        assertEquals(AgentType.VEHICLE, MESSAGES.readContent(pong, AgentReadiness.class).agentType());
        for (Consumer<ACLMessage> mutation : List.<Consumer<ACLMessage>>of(
                message -> message.setContent("{broken"),
                message -> message.setReplyWith(null),
                message -> message.setLanguage("text/plain"))) {
            ACLMessage error = request(target, MessageTypes.PING, mutation);
            assertEquals(ACLMessage.NOT_UNDERSTOOD, error.getPerformative());
            assertNotNull(MESSAGES.readContent(error, ProtocolError.class).reason());
        }
        assertEquals(ACLMessage.NOT_UNDERSTOOD,
                request(target, "UNKNOWN_OPERATION", message -> {}).getPerformative());
        assertEquals(ACLMessage.INFORM, request(target, MessageTypes.PING, message -> {}).getPerformative());
    }

    private ACLMessage request(String target, String type, Consumer<ACLMessage> mutation) throws Exception {
        CompletableFuture<ACLMessage> response = new CompletableFuture<>();
        start(unique(), RequestAgent.class, target, type, mutation, response);
        return response.get(5, TimeUnit.SECONDS);
    }

    private CompletableFuture<String> barrier(List<AgentRegistrationData> expected, long timeout) throws Exception {
        CompletableFuture<String> result = new CompletableFuture<>();
        start(unique(), Coordinator.class, expected, timeout, result);
        return result;
    }

    private AgentRegistrationData registration(String target) {
        return new AgentRegistrationData(target, AgentType.VEHICLE.name(), AgentType.VEHICLE.getServiceType());
    }

    private void start(String name, Class<? extends Agent> type, Object... args) throws Exception {
        agents.add(name);
        container.createNewAgent(name, type.getName(), args).start();
    }

    private String unique() {
        return "test-" + UUID.randomUUID();
    }

    public static class ObservedDispatcher extends DispatcherAgent {
        @Override
        @SuppressWarnings("unchecked")
        protected void onAgentsReady() {
            super.onAgentsReady();
            ((CompletableFuture<Integer>) getArguments()[0]).complete(
                    isReadyForPlanning() ? getAgentRegistry().size() : -1);
        }
    }

    public static class DirectoryProbe extends Agent {
        @Override
        @SuppressWarnings("unchecked")
        protected void setup() {
            CompletableFuture<List<Integer>> result = (CompletableFuture<List<Integer>>) getArguments()[0];
            try {
                List<Integer> counts = new ArrayList<>();
                for (AgentType type : List.of(AgentType.STORE, AgentType.ORDER, AgentType.VEHICLE,
                        AgentType.TIME_WINDOW, AgentType.OPTIMIZER)) {
                    counts.add(new AgentDirectoryService().search(this, type).size());
                }
                result.complete(counts);
            } catch (Exception exception) {
                result.completeExceptionally(exception);
            }
            doDelete();
        }
    }

    public static class Coordinator extends Agent {
        @Override
        @SuppressWarnings("unchecked")
        protected void setup() {
            CompletableFuture<String> result = (CompletableFuture<String>) getArguments()[2];
            addBehaviour(new AgentReadinessBehaviour(this,
                    (List<AgentRegistrationData>) getArguments()[0], (Long) getArguments()[1],
                    () -> result.complete("READY"), result::complete));
        }
    }

    public static class FaultAgent extends Agent {
        @Override
        protected void setup() {
            String mode = (String) getArguments()[0];
            addBehaviour(new CyclicBehaviour(this) {
                @Override
                public void action() {
                    ACLMessage request = receive();
                    if (request == null) {
                        block();
                        return;
                    }
                    if ("silent".equals(mode)) {
                        return;
                    }
                    ACLMessage reply = MESSAGES.createReply(request, ACLMessage.INFORM, MessageTypes.AGENT_READY,
                            new AgentReadiness(AgentType.VEHICLE, AgentType.VEHICLE.getServiceType()));
                    switch (mode) {
                        case "refuse" -> reply.setPerformative(ACLMessage.REFUSE);
                        case "failure" -> reply.setPerformative(ACLMessage.FAILURE);
                        case "malformed" -> reply.setContent("{broken");
                        case "wrong-type" -> reply.setContent("{\"agentType\":\"STORE\",\"serviceType\":\"delivery-store\"}");
                        case "wrong-correlation" -> reply.setInReplyTo("unrelated-request");
                        case "wrong-conversation" -> reply.setConversationId("unrelated-conversation");
                        case "wrong-sender" -> {
                            addBehaviour(new jade.core.behaviours.OneShotBehaviour() {
                                @Override
                                public void action() {
                                    try {
                                        getContainerController().createNewAgent("forger-" + UUID.randomUUID(),
                                                Forger.class.getName(), new Object[]{reply}).start();
                                    } catch (Exception exception) {
                                        throw new IllegalStateException(exception);
                                    }
                                }
                            });
                            return;
                        }
                    }
                    send(reply);
                    if ("duplicate".equals(mode)) {
                        send(reply);
                    }
                }
            });
        }
    }

    public static class Forger extends Agent {
        @Override
        protected void setup() {
            send((ACLMessage) getArguments()[0]);
            doDelete();
        }
    }

    public static class RequestAgent extends Agent {
        @Override
        @SuppressWarnings("unchecked")
        protected void setup() {
            ACLMessage request = MESSAGES.createRequest(new AID((String) getArguments()[0], AID.ISLOCALNAME),
                    (String) getArguments()[1], Map.of(), 3000);
            ((Consumer<ACLMessage>) getArguments()[2]).accept(request);
            CompletableFuture<ACLMessage> result = (CompletableFuture<ACLMessage>) getArguments()[3];
            send(request);
            addBehaviour(new Behaviour(this) {
                private final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                @Override
                public void action() {
                    ACLMessage response = receive();
                    if (response != null) {
                        result.complete(response);
                    } else if (System.nanoTime() >= deadline) {
                        result.completeExceptionally(new IllegalStateException("Нет ACL-ответа"));
                    } else {
                        block(50);
                    }
                }
                @Override
                public boolean done() {
                    return result.isDone();
                }
                @Override
                public int onEnd() {
                    doDelete();
                    return 0;
                }
            });
        }
    }
}
