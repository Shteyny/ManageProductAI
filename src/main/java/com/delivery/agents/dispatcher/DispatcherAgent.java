
package com.delivery.agents.dispatcher;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.domain.enums.AgentType;
import com.delivery.communication.AgentReadinessBehaviour;
import com.delivery.dto.AgentRegistrationData;
import com.delivery.domain.model.DeliveryPlan;
import com.delivery.dto.scheduling.PlanningOptions;
import com.delivery.services.scheduling.SchedulingService;
import com.delivery.services.initialization.InitializationService;

import java.util.ArrayList;
import java.util.List;

/**
 * Центральный координатор процесса доставки.
 *
 * Отвечает за инициализацию системы,
 * координацию агентов и управление процессом доставки.
 */
public class DispatcherAgent extends AbstractDeliveryAgent {

    private final List<AgentRegistrationData> agentRegistry =
            new ArrayList<>();

    private volatile boolean readyForPlanning;
    private volatile String initializationError;
    private volatile DeliveryPlan draftPlan;
    private volatile String schedulingError;
    private SchedulingService schedulingService;

    @Override
    protected void onStart() throws Exception {

        // 1. Регистрируем диспетчера в JADE DF.
        registerInDirectory(AgentType.DISPATCHER);

        System.out.println(
                "[Dispatcher] DispatcherAgent initialized."
        );

        // 2. Запускаем процесс инициализации.
        System.out.println(
                "[Dispatcher] Starting system initialization."
        );

        // 3. Загружаем данные и создаём остальных агентов.
        agentRegistry.addAll(initializeAgents());

        System.out.println(
                "[Dispatcher] Agent registry updated: "
                        + agentRegistry.size()
                        + " agents."
        );

        addBehaviour(new AgentReadinessBehaviour(this, agentRegistry, 10_000,
                this::onAgentsReady, this::onReadinessFailed));
        System.out.println("[Dispatcher] Ожидание подтверждения готовности агентов.");
    }

    protected void onAgentsReady() {
        readyForPlanning = true;
        System.out.println("[Dispatcher] Все агенты готовы. Разрешено формирование расписания.");
        schedulingService = new SchedulingService(this, agentRegistry);
        schedulingService.createDraftPlan(PlanningOptions.defaults(), this::onDraftPlanReady, this::onSchedulingFailed);
    }

    protected List<AgentRegistrationData> initializeAgents() throws Exception {
        return new InitializationService(getContainerController()).initialize();
    }

    protected void onDraftPlanReady(DeliveryPlan plan) {
        draftPlan = plan;
        System.out.println("[Dispatcher] Черновой план сформирован: " + plan.getStatus()
                + ", маршрутов: " + plan.getRoutes().size() + ", заказов: " + plan.getResults().size());
        for (var result : plan.getResults()) {
            if (result.assignment() == null) {
                System.out.println("[Plan] " + result.orderId() + ": не назначен — " + result.reason());
            } else {
                var assignment = result.assignment();
                System.out.printf("[Plan] %s: %s → %s, %02d:%02d–%02d:%02d, окно %s%n",
                        assignment.orderId(), assignment.vehicleId(), assignment.storeId(),
                        assignment.startMinute() / 60, assignment.startMinute() % 60,
                        assignment.endMinute() / 60, assignment.endMinute() % 60, assignment.timeWindowId());
            }
        }
    }

    protected void onSchedulingFailed(String reason) {
        schedulingError = reason;
        draftPlan = schedulingService.getCurrentPlan();
        System.err.println("[Dispatcher] Ошибка планирования: " + reason);
    }

    public DeliveryPlan getDraftPlan() { return draftPlan; }
    public String getSchedulingError() { return schedulingError; }

    protected void onReadinessFailed(String reason) {
        initializationError = reason;
        readyForPlanning = false;
        System.err.println("[Dispatcher] Инициализация не завершена: " + reason);
    }

    public boolean isReadyForPlanning() {
        return readyForPlanning;
    }

    public String getInitializationError() {
        return initializationError;
    }

    public List<AgentRegistrationData> getAgentRegistry() {
        return new ArrayList<>(agentRegistry);
    }
}
