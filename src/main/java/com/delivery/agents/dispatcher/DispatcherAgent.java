package com.delivery.agents.dispatcher;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.communication.*;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.model.DeliveryPlan;
import com.delivery.dto.AgentRegistrationData;
import com.delivery.dto.InitializationData;
import com.delivery.dto.export.ReportSnapshot;
import com.delivery.io.ReportService;
import java.nio.file.Path;
import com.delivery.dto.optimization.*;
import com.delivery.dto.scheduling.PlanningOptions;
import com.delivery.dto.validation.*;
import com.delivery.services.initialization.InitializationService;
import com.delivery.services.optimization.PlanEvaluator;
import com.delivery.services.scheduling.PlanApplicationService;
import com.delivery.services.scheduling.SchedulingService;
import com.delivery.services.validation.ConstraintValidationService;
import jade.core.AID;
import jade.lang.acl.ACLMessage;

import java.util.ArrayList;
import java.util.List;

/** Координация готовности, планирования, независимой проверки и применения улучшений. */
public class DispatcherAgent extends AbstractDeliveryAgent {
    private final List<AgentRegistrationData> agentRegistry = new ArrayList<>();
    private volatile boolean readyForPlanning;
    private volatile String initializationError;
    private volatile DeliveryPlan draftPlan;
    private volatile String schedulingError;
    private SchedulingService schedulingService;
    private InitializationData sourceData;
    private PlanningOptions planningOptions;
    private final OptimizationOptions optimizationOptions = OptimizationOptions.defaults();
    private volatile ReplanningRequest replanningRequest;
    private int repairAttempts;
    private boolean optimizationStarted;
    private volatile Path exportedReportDirectory;
    private volatile String exportError;

    @Override protected void onStart() throws Exception {
        planningOptions = PlanningOptions.defaults();
        registerInDirectory(AgentType.DISPATCHER);
        try { agentRegistry.addAll(initializeAgents()); }
        catch (Exception exception) { initializationError = exception.getMessage(); completeFailure(initializationError); throw exception; }
        addBehaviour(new AgentReadinessBehaviour(this, agentRegistry, getReadinessTimeoutMillis(),
                this::onAgentsReady, this::onReadinessFailed));
        System.out.println("[Dispatcher] Ожидание подтверждения готовности агентов.");
    }

    protected void onAgentsReady() {
        readyForPlanning = true;
        System.out.println("[Dispatcher] Все агенты готовы. Разрешено формирование расписания.");
        startScheduling();
    }

    private void startScheduling() {
        schedulingService = new SchedulingService(this, agentRegistry);
        schedulingService.createDraftPlan(planningOptions, this::onDraftPlanReady, this::onSchedulingFailed);
    }

    protected List<AgentRegistrationData> initializeAgents() throws Exception {
        InitializationService initialization = new InitializationService(getContainerController());
        List<AgentRegistrationData> registrations = initialization.initialize();
        rememberInitializationData(initialization.getInitializationData());
        return registrations;
    }

    /** Отдельная копия исходных данных не меняется вместе с моделями агентов. */
    protected final void rememberInitializationData(InitializationData data) {
        sourceData = new com.fasterxml.jackson.databind.ObjectMapper().convertValue(data, InitializationData.class);
    }

    protected void onDraftPlanReady(DeliveryPlan plan) {
        ValidationReport report = validate(plan);
        draftPlan = plan;
        if (!report.isValid()) {
            plan.setStatus("REQUIRES_REPLANNING");
            onPlanRejected(plan, report);
            return;
        }
        replanningRequest = null;
        if (!optimizationStarted) {
            optimizationStarted = true;
            requestOptimization(plan);
        } else onPlanReady(plan);
    }

    protected void onPlanRejected(DeliveryPlan plan, ValidationReport report) {
        replanningRequest = new ReplanningRequest(plan.getId(), report);
        System.err.println("[Validation] План возвращён на переразмещение: " + report.violations().size() + " нарушений.");
        for (var violation : report.violations()) {
            System.err.println("[Validation] " + violation.code() + " | заказ: " + violation.orderId()
                    + " | ресурс: " + violation.resourceId() + " | " + violation.message());
        }
        if (repairAttempts >= 1) {
            System.err.println("[Dispatcher] Повторная проверка не пройдена. Лимит переразмещений исчерпан.");
            onPlanReady(plan);
            return;
        }
        repairAttempts++;
        new PlanApplicationService(this, agentRegistry).resetOrders(this::startScheduling, this::onSchedulingFailed);
    }

    private void requestOptimization(DeliveryPlan baseline) {
        AgentRegistrationData optimizer = agentRegistry.stream().filter(r -> AgentType.OPTIMIZER.name().equals(r.getAgentType())).findFirst().orElse(null);
        if (optimizer == null) { keepBaseline(baseline, "OPTIMIZER_UNAVAILABLE", 0, 0); return; }
        var task = new OptimizationRequest(baseline, sourceData, planningOptions, optimizationOptions);
        addBehaviour(new AclRequestBehaviour(this, new AID(optimizer.getLocalName(), AID.ISLOCALNAME),
                MessageTypes.OPTIMIZE_PLAN, task, optimizationOptions.timeLimitMillis() + 5000,
                reply -> {
                    OptimizationResult proposed;
                    try {
                        if (reply.getPerformative() != ACLMessage.INFORM || !MessageTypes.OPTIMIZATION_RESULT.equals(reply.getOntology())) {
                            throw new IllegalArgumentException("Оптимизатор не вернул предложение.");
                        }
                        proposed = messages.readContent(reply, OptimizationResult.class);
                        if (proposed.plan() == null || proposed.report() == null
                                || !validate(proposed.plan()).isValid()) throw new IllegalArgumentException("Некорректное предложение оптимизатора.");
                    } catch (IllegalArgumentException exception) {
                        System.err.println("[Optimizer] " + exception.getMessage());
                        keepBaseline(baseline, "OPTIMIZER_ERROR", 0, 0);
                        return;
                    }
                    considerProposal(baseline, proposed);
                }, reason -> {
                    System.err.println("[Optimizer] " + reason);
                    keepBaseline(baseline, "OPTIMIZER_TIMEOUT", 0, 0);
                }));
    }

    private void considerProposal(DeliveryPlan baseline, OptimizationResult proposed) {
        PlanEvaluator evaluator = new PlanEvaluator();
        PlanScore initial = evaluator.evaluate(baseline, sourceData, optimizationOptions);
        PlanScore score = evaluator.evaluate(proposed.plan(), sourceData, optimizationOptions);
        if (!evaluator.preservesAssignments(baseline, proposed.plan()) || score.compareTo(initial) >= 0) {
            keepBaseline(baseline, proposed.report().stopReason(), proposed.report().candidatesEvaluated(), 0);
            return;
        }
        new PlanApplicationService(this, agentRegistry).replace(proposed.plan(), baseline, planningOptions, applied -> {
            ValidationReport report = validate(applied);
            if (!report.isValid()) { onSchedulingFailed("Применённый план не прошёл контрольную проверку."); return; }
            applied.setOptimizationReport(new OptimizationReport(initial, score, proposed.report().candidatesEvaluated(),
                    proposed.report().acceptedMoves(), proposed.report().stopReason(), true));
            draftPlan = applied;
            onPlanReady(applied);
        }, reason -> {
            System.err.println("[Optimizer] Исходный план восстановлен: " + reason);
            keepBaseline(baseline, "APPLY_FAILED_RESTORED", proposed.report().candidatesEvaluated(), 0);
        }, this::onSchedulingFailed);
    }

    private void keepBaseline(DeliveryPlan baseline, String reason, int candidates, int accepted) {
        PlanScore score = new PlanEvaluator().evaluate(baseline, sourceData, optimizationOptions);
        baseline.setOptimizationReport(new OptimizationReport(score, score, candidates, accepted, reason, false));
        draftPlan = baseline;
        onPlanReady(baseline);
    }

    private ValidationReport validate(DeliveryPlan plan) {
        ValidationReport report = new ConstraintValidationService().validate(plan, sourceData, planningOptions);
        plan.setValidationReport(report);
        return report;
    }

    /** Финальная точка: после проверок и применения/восстановления живых броней. */
    protected void onPlanReady(DeliveryPlan plan) {
        saveReport(plan);
        if ("REQUIRES_REPLANNING".equals(plan.getStatus())) { notifyRunCompletion(plan); return; }
        System.out.println("[Validation] Жёсткие ограничения плана проверены: нарушений нет.");
        System.out.println("[Dispatcher] План сформирован: " + plan.getStatus()
                + ", маршрутов: " + plan.getRoutes().size() + ", заказов: " + plan.getResults().size());
        if (plan.getOptimizationReport() != null) {
            var report = plan.getOptimizationReport();
            System.out.printf("[Optimizer] Оценка %.6f → %.6f, неназначенных %d → %d, применено: %s, причина: %s%n",
                    report.initialScore().objective(), report.finalScore().objective(),
                    report.initialScore().unplacedOrders(), report.finalScore().unplacedOrders(), report.applied(), report.stopReason());
        }
        for (var result : plan.getResults()) {
            if (result.assignment() == null) System.out.println("[Plan] " + result.orderId() + ": не назначен — " + result.reason());
            else {
                var a = result.assignment();
                System.out.printf("[Plan] %s: %s → %s, %02d:%02d–%02d:%02d, окно %s%n",
                        a.orderId(), a.vehicleId(), a.storeId(), a.startMinute() / 60, a.startMinute() % 60,
                        a.endMinute() / 60, a.endMinute() % 60, a.timeWindowId());
            }
        }
        notifyRunCompletion(plan);
    }

    private void notifyRunCompletion(DeliveryPlan plan) {
        var completion = runCompletion();
        if (completion != null) {
            if (exportError == null) completion.future().complete(plan);
            else completion.future().completeExceptionally(new IllegalStateException(exportError));
        }
    }

    protected void onSchedulingFailed(String reason) {
        schedulingError = reason;
        if (draftPlan == null) draftPlan = schedulingService.getCurrentPlan();
        draftPlan.setStatus("FAILED");
        draftPlan.setValidationReport(null);
        System.err.println("[Dispatcher] Ошибка планирования: " + reason);
        saveReport(draftPlan);
        completeFailure(reason);
    }

    protected Path getReportOutputDirectory() {
        return Path.of(System.getProperty("delivery.outputDir", "data/output"));
    }

    private void saveReport(DeliveryPlan plan) {
        try {
            exportedReportDirectory = new ReportService().save(new ReportSnapshot(2, plan, sourceData,
                    planningOptions, optimizationOptions, schedulingError), getReportOutputDirectory());
            exportError = null;
            System.out.println("[Export] Отчёт сохранён: " + exportedReportDirectory);
        } catch (Exception exception) {
            exportedReportDirectory = null;
            exportError = "Не удалось сохранить отчёт: " + exception.getMessage();
            System.err.println("[Export] " + exportError);
        }
    }

    public Path getExportedReportDirectory() { return exportedReportDirectory; }
    public String getExportError() { return exportError; }

    protected void onReadinessFailed(String reason) {
        initializationError = reason; readyForPlanning = false;
        var errors = new com.delivery.infrastructure.jade.AgentGroupLifecycle().stop(getContainerController(), agentRegistry);
        if (!errors.isEmpty()) initializationError += "; ошибки остановки: " + errors;
        System.err.println("[Dispatcher] Инициализация не завершена: " + initializationError);
        completeFailure(initializationError);
    }

    @Override protected void onInitializationFailed(Exception exception) {
        initializationError = exception.getMessage();
        completeFailure(initializationError);
    }

    protected long getReadinessTimeoutMillis() { return 10_000; }

    private com.delivery.config.RunCompletion runCompletion() {
        Object[] args = getArguments();
        if (args != null) for (Object argument : args) if (argument instanceof com.delivery.config.RunCompletion completion) return completion;
        return null;
    }
    private void completeFailure(String reason) {
        var completion = runCompletion();
        if (completion != null) completion.future().completeExceptionally(new IllegalStateException(reason));
    }

    public ReplanningRequest getReplanningRequest() { return replanningRequest; }
    public DeliveryPlan getDraftPlan() { return draftPlan; }
    public String getSchedulingError() { return schedulingError; }
    public boolean isReadyForPlanning() { return readyForPlanning; }
    public String getInitializationError() { return initializationError; }
    public List<AgentRegistrationData> getAgentRegistry() { return new ArrayList<>(agentRegistry); }
}
