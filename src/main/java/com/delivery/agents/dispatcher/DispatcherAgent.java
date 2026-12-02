package com.delivery.agents.dispatcher;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.communication.MessageTypes;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.model.DeliveryPlan;
import com.delivery.domain.model.Order;
import com.delivery.domain.model.Route;
import com.delivery.domain.model.Vehicle;
import com.delivery.dto.AgentReadyPayload;
import com.delivery.dto.AgentRegistrationData;
import com.delivery.dto.InitializationData;
import com.delivery.dto.OptimizationRequest;
import com.delivery.dto.OptimizationResult;
import com.delivery.dto.OrderAssignmentResult;
import com.delivery.gui.GuiSyncBridge;
import com.delivery.io.ReportExporter;
import com.delivery.services.initialization.InitializationService;
import com.delivery.services.scheduling.SchedulingService;
import com.delivery.services.validation.ConstraintValidationService;
import com.delivery.services.validation.ConstraintViolation;
import com.delivery.services.validation.ValidationResult;
import jade.core.AID;
import jade.core.behaviours.WakerBehaviour;
import jade.lang.acl.ACLMessage;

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

    private final SchedulingService schedulingService =
            new SchedulingService();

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

        System.out.println("[Dispatcher] Starting system initialization.");
        initializationService = new InitializationService(getContainerController());

        agentRegistry.addAll(initializationService.initialize());
        System.out.println(
                "[Dispatcher] Agent registry updated: "
                        + agentRegistry.size()
                        + " agents."
        );

        addBehaviour(new WakerBehaviour(this, READINESS_TIMEOUT_MS) {
            @Override
            protected void onWake() {
                if (!allAgentsReadyTriggered) {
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
        if (message.getPerformative() == ACLMessage.INFORM
                && MessageTypes.AGENT_READY.equals(message.getProtocol())) {

            AgentReadyPayload payload = getMessageFactory()
                    .parsePayload(message, AgentReadyPayload.class);

            String readyName = (payload != null && payload.getLocalName() != null
                    && !payload.getLocalName().isBlank())
                    ? payload.getLocalName()
                    : (message.getSender() != null ? message.getSender().getLocalName() : null);

            if (readyName != null) {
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

            if (res != null) {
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

        if (message.getPerformative() == ACLMessage.INFORM
                && MessageTypes.OPTIMIZE_PLAN.equals(message.getProtocol())) {

            OptimizationResult optRes = getMessageFactory()
                    .parsePayload(message, OptimizationResult.class);
            if (optRes != null) {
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
            List<AID> orderAgents = findAgents(AgentType.ORDER);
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
                send(request);
            }

            addBehaviour(new WakerBehaviour(this, SCHEDULING_TIMEOUT_MS) {
                @Override
                protected void onWake() {
                    if (!draftPlanBuilt) {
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
        }
    }

    private synchronized void finalizeDraftPlan() {
        if (draftPlanBuilt) {
            return;
        }
        draftPlanBuilt = true;

        draftPlan = schedulingService.createDraftPlan(assignmentResults);
        finalPlan = draftPlan;
        System.out.println(
                "[Dispatcher] Draft plan created: id=" + draftPlan.getId()
                        + ", routes=" + draftPlan.getRoutes().size()
                        + ", unassigned=" + draftPlan.getUnassignedOrders().size()
        );

        for (Route route : draftPlan.getRoutes()) {
            System.out.println(
                    "[Dispatcher] Route " + route.getId()
                            + " | vehicle=" + route.getVehicleId()
                            + " | load=" + route.getTotalLoad()
                            + " | stops=" + route.getAssignments().size()
            );
        }

        InitializationData loadedData = initializationService != null
                ? initializationService.getLastLoadedData()
                : null;

        draftValidationResult = validationService.validatePlan(draftPlan, loadedData);
        if (draftValidationResult.isValid()) {
            draftPlan.setStatus("VALIDATED");
            System.out.println("[Dispatcher] Draft plan passed hard constraint validation.");
            requestPlanOptimization(draftPlan, loadedData);
        } else {
            draftPlan.setStatus("INVALID");
            System.err.println(
                    "[Dispatcher] Draft plan has " + draftValidationResult.getViolations().size()
                            + " constraint violation(s):"
            );
            for (ConstraintViolation violation : draftValidationResult.getViolations()) {
                System.err.println("  - " + violation);
            }
            exportReports(draftPlan);
        }
    }

    private void requestPlanOptimization(DeliveryPlan plan, InitializationData data) {
        try {
            List<AID> optimizers = findAgents(AgentType.OPTIMIZER);
            if (optimizers.isEmpty()) {
                System.err.println("[Dispatcher] No OPTIMIZER agent found in DF. Skipping optimization.");
                exportReports(plan);
                return;
            }

            System.out.println("[Dispatcher] Requesting plan optimization from " + optimizers.get(0).getLocalName());
            ACLMessage optRequest = getMessageFactory().createRequest(
                    optimizers.get(0),
                    MessageTypes.OPTIMIZE_PLAN,
                    new OptimizationRequest(plan, data)
            );
            send(optRequest);

            addBehaviour(new WakerBehaviour(this, OPTIMIZATION_TIMEOUT_MS) {
                @Override
                protected void onWake() {
                    if (!optimizationCompleted) {
                        System.err.println("[Dispatcher] Optimization timeout reached.");
                        exportReports(plan);
                    }
                }
            });
        } catch (Exception ex) {
            System.err.println("[Dispatcher] Failed to request optimization: " + ex.getMessage());
            ex.printStackTrace();
            exportReports(plan);
        }
    }

    private synchronized void onOptimizationFinished(OptimizationResult result) {
        if (optimizationCompleted) {
            return;
        }
        optimizationCompleted = true;
        this.optimizationResult = result;

        if (result.getOptimizedPlan() != null) {
            this.finalPlan = result.getOptimizedPlan();
        }

        System.out.println("[Dispatcher] Optimization finished: " + result.getSummary());
        if (finalPlan != null) {
            System.out.println(
                    "[Dispatcher] Final plan status=" + finalPlan.getStatus()
                            + ", routes=" + finalPlan.getRoutes().size()
            );
        }

        exportReports(finalPlan);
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
