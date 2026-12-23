package com.delivery.agents.dispatcher;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.communication.MessageTypes;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.model.DeliveryPlan;
import com.delivery.domain.model.Order;
import com.delivery.domain.model.Vehicle;
import com.delivery.dto.AgentReadyPayload;
import com.delivery.dto.AgentRegistrationData;
import com.delivery.dto.InitializationData;
import com.delivery.dto.OptimizationRequest;
import com.delivery.dto.OptimizationResult;
import com.delivery.dto.OrderAssignmentResult;
import com.delivery.gui.GuiSyncBridge;
import com.delivery.io.ReportExporter;
import com.delivery.infrastructure.jade.AgentFactory;
import com.delivery.services.initialization.InitializationService;
import com.delivery.services.validation.ConstraintValidationService;
import com.delivery.services.validation.ValidationResult;
import jade.core.AID;
import jade.core.behaviours.WakerBehaviour;
import jade.lang.acl.ACLMessage;

import com.delivery.services.scheduling.PlanningCommand;
import com.delivery.services.scheduling.RentalPlanning;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Центральный координатор процесса доставки.
 *
 * Отвечает за инициализацию системы, ожидание готовности агентов,
 * приём динамических заказов/автомобилей от клиентов и координацию этапов.
 */
public class DispatcherAgent extends AbstractDeliveryAgent {

    private final RentalPlanning rental = new RentalPlanning(this);
    private PlanningCommand running;
    private String optimizationId;

    @Override
    protected void takeDown() {
        rental.releaseAll();
        super.takeDown();
    }

    private long revision;
    private final Set<String> pendingOrders = new HashSet<>();

    private void replaceDataset(PlanningCommand next) throws Exception {
        revision++;
        rental.releaseAll();
        for (var entry : agentRegistry) {
            try {
                getContainerController().getAgent(entry.getLocalName()).kill();
            } catch (jade.wrapper.ControllerException ex) {
                System.err.println("Cannot stop " + entry.getLocalName() + ": " + ex);
            }
        }
        agentRegistry.clear();
        readyAgentNames.clear();
        pendingOrders.clear();
        assignmentResults.clear();
        allAgentsReadyTriggered = schedulingStarted = draftPlanBuilt = false;
        var data = next.data();
        data.setVehicles(new ArrayList<>(data.getVehicles().stream().filter(v -> v.rental == null).toList()));
        agentRegistry.addAll(new AgentFactory(revision).createAgents(getContainerController(), data));
        awaitReadiness();
        checkAllAgentsReady();
    }

    private void command(PlanningCommand command) throws Exception {
        if (command.data() == null) {
            rental.releaseAll();
            optimizationId = null;
            command.callback().accept(new PlanningCommand.Result(null, null, null, null));
            return;
        }
        running = command;
        optimizationId = null;
        if (command.baseline() == null) {
            replaceDataset(command);
        } else {
            optimizationCompleted = false;
            rental.requestAlternatives(command.baseline(), command.data(),
                    () -> requestPlanOptimization(command.baseline(), command.data()));
        }
    }

    private static final long READINESS_TIMEOUT_MS = 10_000L;
    private static final long SCHEDULING_TIMEOUT_MS = 15_000L;
    private static final long OPTIMIZATION_TIMEOUT_MS = 15_000L;

    private static final Path DEFAULT_CSV_OUTPUT =
            Paths.get("data", "output", "delivery-plan.csv");
    private static final Path DEFAULT_EXCEL_OUTPUT =
            Paths.get("data", "output", "delivery-plan.xlsx");

    private final List<AgentRegistrationData> agentRegistry =
            new ArrayList<>();

    private final Set<String> readyAgentNames =
            new HashSet<>();

    private final List<OrderAssignmentResult> assignmentResults =
            new ArrayList<>();


    private final ConstraintValidationService validationService =
            new ConstraintValidationService();

    private final ReportExporter reportExporter =
            new ReportExporter();

    private InitializationService initializationService;
    private boolean allAgentsReadyTriggered = false;
    private boolean schedulingStarted = false;
    private boolean draftPlanBuilt = false;
    private boolean optimizationCompleted = false;
    private int expectedOrderCount = 0;
    private DeliveryPlan draftPlan;
    private DeliveryPlan finalPlan;
    private ValidationResult draftValidationResult;
    private OptimizationResult optimizationResult;

    @Override
    protected void onStart() throws Exception {
        registerInDirectory(AgentType.DISPATCHER);
        System.out.println("[Dispatcher] DispatcherAgent initialized.");

        if (getArguments() != null && getArguments().length > 0 && "interactive".equals(getArguments()[0])) {
            setEnabledO2ACommunication(true, 0);
            if (getArguments().length > 1 && getArguments()[1] instanceof java.util.concurrent.CompletableFuture<?> ready)
                ready.complete(null);
            getContainerController().createNewAgent("optimizer-main",
                    com.delivery.agents.optimizer.OptimizerAgent.class.getName(), new Object[0]).start();
            addBehaviour(new jade.core.behaviours.TickerBehaviour(this, 50) {
                protected void onTick() {
                    if (getO2AObject() instanceof PlanningCommand next) {
                        try { command(next); }
                        catch (Exception error) {
                            next.callback().accept(new PlanningCommand.Result(null, null, null, error.toString()));
                        }
                    }
                }
            });
            return;
        }
        System.out.println("[Dispatcher] Starting system initialization.");
        initializationService = new InitializationService(getContainerController());

        agentRegistry.addAll(initializationService.initialize());
        System.out.println(
                "[Dispatcher] Agent registry updated: "
                        + agentRegistry.size()
                        + " agents."
        );

        awaitReadiness();
    }

    private void awaitReadiness() {
        long version = revision;
        addBehaviour(new WakerBehaviour(this, READINESS_TIMEOUT_MS) {
            @Override
            protected void onWake() {
                if (version == revision && !allAgentsReadyTriggered) {
                    Set<String> expected = getExpectedAgentNames();
                    expected.removeAll(readyAgentNames);
                    System.err.println(
                            "[Dispatcher] Readiness timeout reached. Missing ready confirmations from: "
                                    + expected
                    );
                    triggerAllAgentsReady();
                }
            }
        });

        System.out.println("[Dispatcher] Waiting for agents readiness confirmations...");
    }

    @Override
    protected void handleAclMessage(ACLMessage message) {
        if ("rental-v1".equals(message.getOntology())) {
            rental.receive(message);
            return;
        }
        if (message.getPerformative() == ACLMessage.INFORM
                && MessageTypes.AGENT_READY.equals(message.getProtocol())) {

            if (agentRegistry.isEmpty()) return;
            AgentReadyPayload payload = getMessageFactory()
                    .parsePayload(message, AgentReadyPayload.class);

            String readyName = (payload != null && payload.getLocalName() != null
                    && !payload.getLocalName().isBlank())
                    ? payload.getLocalName()
                    : (message.getSender() != null ? message.getSender().getLocalName() : null);

            if (readyName != null && getExpectedAgentNames().contains(readyName)) {
                readyAgentNames.add(readyName);
                System.out.println(
                        "[Dispatcher] Agent ready: " + readyName
                                + " (" + readyAgentNames.size() + "/" + agentRegistry.size() + ")"
                );
                checkAllAgentsReady();
            }
            return;
        }

        if (message.getPerformative() == ACLMessage.INFORM
                && MessageTypes.ADD_ORDER.equals(message.getProtocol())) {

            Order newOrder = getMessageFactory().parsePayload(message, Order.class);
            String senderName = message.getSender() != null ? message.getSender().getLocalName() : "remote-client";
            if (newOrder != null) {
                System.out.println(
                        "[Dispatcher] Received ADD_ORDER from " + senderName
                                + ": id=" + newOrder.getId()
                                + ", store=" + newOrder.getStoreId()
                                + ", qty=" + newOrder.getQuantity()
                );
                GuiSyncBridge.notifyOrderReceived(newOrder, senderName);
            }
            return;
        }

        if (message.getPerformative() == ACLMessage.INFORM
                && MessageTypes.ADD_VEHICLE.equals(message.getProtocol())) {

            Vehicle newVehicle = getMessageFactory().parsePayload(message, Vehicle.class);
            String senderName = message.getSender() != null ? message.getSender().getLocalName() : "remote-client";
            if (newVehicle != null) {
                System.out.println(
                        "[Dispatcher] Received ADD_VEHICLE from " + senderName
                                + ": id=" + newVehicle.getId()
                                + ", capacity=" + newVehicle.getCapacity()
                                + ", costPerKm=" + newVehicle.getCostPerKm()
                );
                GuiSyncBridge.notifyVehicleReceived(newVehicle, senderName);
            }
            return;
        }

        if (message.getPerformative() == ACLMessage.INFORM
                && MessageTypes.ORDER_ASSIGNMENT_RESULT.equals(message.getProtocol())) {

            OrderAssignmentResult res = getMessageFactory()
                    .parsePayload(message, OrderAssignmentResult.class);

            if (res != null && !draftPlanBuilt && pendingOrders.remove(message.getConversationId())) {
                assignmentResults.add(res);
                System.out.println(
                        "[Dispatcher] Received result for order " + res.getOrderId()
                                + ": status=" + res.getStatus()
                                + ", vehicle=" + res.getVehicleId()
                                + ", window=" + res.getTimeWindowId()
                                + " (" + assignmentResults.size() + "/" + expectedOrderCount + ")"
                );
                if (assignmentResults.size() >= expectedOrderCount) {
                    finalizeDraftPlan();
                }
            }
            return;
        }

        if (message.getPerformative() == ACLMessage.FAILURE && optimizationId != null
                && optimizationId.equals(message.getConversationId())) {
            optimizationFailure();
            return;
        }
        if (message.getPerformative() == ACLMessage.INFORM
                && MessageTypes.OPTIMIZE_PLAN.equals(message.getProtocol())) {

            OptimizationResult optRes = getMessageFactory()
                    .parsePayload(message, OptimizationResult.class);
            if (optRes != null && message.getConversationId().equals(optimizationId)) {
                onOptimizationFinished(optRes);
            }
            return;
        }

        super.handleAclMessage(message);
    }

    private void checkAllAgentsReady() {
        if (allAgentsReadyTriggered) {
            return;
        }
        Set<String> expectedNames = getExpectedAgentNames();
        if (readyAgentNames.containsAll(expectedNames)) {
            triggerAllAgentsReady();
        }
    }

    private synchronized void triggerAllAgentsReady() {
        if (allAgentsReadyTriggered) {
            return;
        }
        allAgentsReadyTriggered = true;
        System.out.println(
                "[Dispatcher] All registered agents are ready. Proceeding to next phase."
        );
        onAllAgentsReady();
    }

    protected void onAllAgentsReady() {
        if (schedulingStarted) {
            return;
        }
        schedulingStarted = true;

        try {
            List<AID> orderAgents = initializationService != null ? findAgents(AgentType.ORDER)
                    : agentRegistry.stream().filter(a -> AgentType.ORDER.name().equals(a.getAgentType()))
                    .map(a -> new AID(a.getLocalName(), AID.ISLOCALNAME)).toList();
            expectedOrderCount = orderAgents.size();

            if (expectedOrderCount == 0) {
                System.out.println("[Dispatcher] No ORDER agents found. Building empty draft plan.");
                finalizeDraftPlan();
                return;
            }

            System.out.println(
                    "[Dispatcher] Starting draft scheduling for " + expectedOrderCount + " orders."
            );

            for (AID orderAid : orderAgents) {
                ACLMessage request = getMessageFactory().createRequest(
                        orderAid,
                        MessageTypes.START_SCHEDULING,
                        orderAid.getLocalName()
                );
                pendingOrders.add(request.getConversationId());
                send(request);
            }

            long version = revision;
            addBehaviour(new WakerBehaviour(this, SCHEDULING_TIMEOUT_MS) {
                @Override
                protected void onWake() {
                    if (version == revision && !draftPlanBuilt) {
                        System.err.println(
                                "[Dispatcher] Scheduling timeout reached. Collected "
                                        + assignmentResults.size() + "/" + expectedOrderCount + " results."
                        );
                        finalizeDraftPlan();
                    }
                }
            });

        } catch (Exception exception) {
            System.err.println("[Dispatcher] Failed to start scheduling: " + exception.getMessage());
            exception.printStackTrace();
            if (initializationService == null) {
                running.callback().accept(new PlanningCommand.Result(null, null, null, exception.toString()));
            }
        }
    }

    private synchronized void finalizeDraftPlan() {
        if (draftPlanBuilt) {
            return;
        }
        draftPlanBuilt = true;

        PlanningCommand request = running;
        InitializationData input = request == null ? initializationService.getLastLoadedData() : request.data();
        rental.begin(input, assignmentResults, plan -> {
            draftPlan = plan;
            finalPlan = plan;
            draftValidationResult = validationService.validatePlan(plan, input);
            plan.setStatus(draftValidationResult.isValid() ? "VALIDATED" : "INVALID");
            if (request == null) exportReports(plan);
            else request.callback().accept(new PlanningCommand.Result(input, plan, null, null));
        });
    }

    private void requestPlanOptimization(DeliveryPlan plan, InitializationData data) {
        try {
            var factory = new AgentFactory(revision);
            for (Vehicle v : data.getVehicles()) {
                if (v.rental != null && !getExpectedAgentNames().contains(factory.buildLocalName("vehicle", v.getId()))) {
                    agentRegistry.add(factory.addRental(getContainerController(), v));
                }
            }
            var request = new OptimizationRequest(plan, data);
            request.setSuffix("-run" + revision);
            List<AID> optimizers = findAgents(AgentType.OPTIMIZER);
            if (optimizers.isEmpty()) {
                System.err.println("[Dispatcher] No OPTIMIZER agent found in DF. Skipping optimization.");
                optimizationFailure();
                return;
            }

            System.out.println("[Dispatcher] Requesting plan optimization from " + optimizers.get(0).getLocalName());
            ACLMessage optRequest = getMessageFactory().createRequest(
                    optimizers.get(0),
                    MessageTypes.OPTIMIZE_PLAN,
                    request
            );
            optimizationId = optRequest.getConversationId();
            send(optRequest);

            addBehaviour(new WakerBehaviour(this, OPTIMIZATION_TIMEOUT_MS) {
                @Override
                protected void onWake() {
                    if (!optimizationCompleted && optRequest.getConversationId().equals(optimizationId)) {
                        System.err.println("[Dispatcher] Optimization timeout reached.");
                        optimizationFailure();
                    }
                }
            });
        } catch (Exception ex) {
            System.err.println("[Dispatcher] Failed to request optimization: " + ex.getMessage());
            ex.printStackTrace();
            optimizationFailure();
        }
    }

    private void settleRentals(DeliveryPlan selected) {
        var factory = new AgentFactory(revision);
        var data = running.data();
        for (Vehicle v : data.getVehicles()) {
            if (v.rental == null || selected.getRoutes().stream().anyMatch(r -> r.getVehicleId().equals(v.getId()))) continue;
            String name = factory.buildLocalName("vehicle", v.getId());
            if (agentRegistry.removeIf(entry -> name.equals(entry.getLocalName()))) {
                readyAgentNames.remove(name);
                try { getContainerController().getAgent(name).kill(); }
                catch (jade.wrapper.ControllerException error) { System.err.println(error); }
            }
        }
        rental.retain(selected, data);
    }

    private void optimizationFailure() {
        settleRentals(running.baseline());
        optimizationId = null;
        running.callback().accept(new PlanningCommand.Result(null, null, null, "Не удалось согласовать план. Сохранён предыдущий вариант."));
    }

    private synchronized void onOptimizationFinished(OptimizationResult result) {
        if (optimizationCompleted) {
            return;
        }
        optimizationCompleted = true;
        this.optimizationResult = result;
        finalPlan = result.getOptimizedPlan();
        optimizationId = null;
        settleRentals(finalPlan);
        running.callback().accept(new PlanningCommand.Result(running.data(), finalPlan, result, null));
    }

    private void exportReports(DeliveryPlan planToExport) {
        try {
            reportExporter.exportCsv(
                    DEFAULT_CSV_OUTPUT,
                    planToExport,
                    draftValidationResult,
                    optimizationResult
            );
            System.out.println(
                    "[Dispatcher] CSV report exported: " + DEFAULT_CSV_OUTPUT.toAbsolutePath()
            );

            reportExporter.exportExcel(
                    DEFAULT_EXCEL_OUTPUT,
                    planToExport,
                    draftValidationResult,
                    optimizationResult
            );
            System.out.println(
                    "[Dispatcher] Excel report exported: " + DEFAULT_EXCEL_OUTPUT.toAbsolutePath()
            );
        } catch (Exception ex) {
            System.err.println("[Dispatcher] Failed to export reports: " + ex.getMessage());
            ex.printStackTrace();
        }
    }

    private Set<String> getExpectedAgentNames() {
        return agentRegistry.stream()
                .map(AgentRegistrationData::getLocalName)
                .collect(Collectors.toSet());
    }

    public List<AgentRegistrationData> getAgentRegistry() {
        return new ArrayList<>(agentRegistry);
    }

    public Set<String> getReadyAgentNames() {
        return new HashSet<>(readyAgentNames);
    }

    public DeliveryPlan getDraftPlan() {
        return draftPlan;
    }

    public DeliveryPlan getFinalPlan() {
        return finalPlan;
    }

    public ValidationResult getDraftValidationResult() {
        return draftValidationResult;
    }

    public OptimizationResult getOptimizationResult() {
        return optimizationResult;
    }
}
