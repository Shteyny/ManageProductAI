package com.delivery.communication;

import com.delivery.agents.dispatcher.DispatcherAgent;
import com.delivery.agents.vehicle.VehicleAgent;
import com.delivery.agents.timewindow.TimeWindowAgent;
import com.delivery.domain.model.*;
import com.delivery.domain.model.Order;
import com.delivery.dto.InitializationData;
import com.delivery.dto.scheduling.*;
import com.delivery.domain.enums.OrderStatus;
import com.delivery.infrastructure.jade.AgentFactory;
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
    private static java.nio.file.Path reportRoot;
    private static String previousOutputDirectory;
    private final List<String> agents = new ArrayList<>();
    private static final MessageFactory MESSAGES = new MessageFactory();

    @BeforeAll
    static void startPlatform() throws Exception {
        reportRoot = java.nio.file.Files.createTempDirectory("delivery-report-test-");
        previousOutputDirectory = System.getProperty("delivery.outputDir");
        System.setProperty("delivery.outputDir", reportRoot.toString());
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
        if (previousOutputDirectory == null) System.clearProperty("delivery.outputDir");
        else System.setProperty("delivery.outputDir", previousOutputDirectory);
        if (reportRoot != null) try (var paths = java.nio.file.Files.walk(reportRoot)) {
            for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) java.nio.file.Files.deleteIfExists(path);
        }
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
                message -> message.setOntology(null),
                message -> message.setLanguage("text/plain"))) {
            ACLMessage error = request(target, MessageTypes.PING, mutation);
            assertEquals(ACLMessage.NOT_UNDERSTOOD, error.getPerformative());
            assertNotNull(MESSAGES.readContent(error, ProtocolError.class).reason());
        }
        assertEquals(ACLMessage.NOT_UNDERSTOOD,
                request(target, "UNKNOWN_OPERATION", message -> {}).getPerformative());
        assertEquals(ACLMessage.REFUSE, request(target, MessageTypes.PING,
                message -> message.setReplyByDate(new java.util.Date(System.currentTimeMillis() - 10_000))).getPerformative());
        assertEquals(ACLMessage.INFORM, request(target, MessageTypes.PING, message -> {}).getPerformative());
    }

    @Test
    void buildsChronologicalRouteAndHonorsOrderPriority() throws Exception {
        InitializationData data = dataset(10, "09:00", "11:00");
        data.setOrders(List.of(order("LOW", 4, 1, "S"), order("HIGH", 6, 9, "S")));
        DeliveryPlan plan = schedule(data);
        assertEquals("DRAFT", plan.getStatus());
        assertEquals(List.of("HIGH", "LOW"), plan.getResults().stream().map(OrderPlanningResult::orderId).toList());
        assertEquals(1, plan.getRoutes().size());
        var stops = plan.getRoutes().get(0).getStops();
        assertEquals(List.of(1, 2), stops.stream().map(RouteStop::sequence).toList());
        assertEquals(List.of(540, 570), stops.stream().map(s -> s.assignment().startMinute()).toList());
        assertEquals(10, stops.stream().mapToInt(s -> s.assignment().quantity()).sum());
    }

    @ParameterizedTest
    @ValueSource(strings = {"capacity", "window"})
    void capacityAndWindowExhaustionProduceExplicitUnplacedResults(String limit) throws Exception {
        InitializationData data = dataset("capacity".equals(limit) ? 7 : 100,
                "09:00", "capacity".equals(limit) ? "11:00" : "09:30");
        data.setOrders(List.of(order("A", 6, 5, "S"), order("B", 2, 1, "S")));
        DeliveryPlan plan = schedule(data);
        assertEquals("PARTIAL", plan.getStatus());
        assertEquals(OrderStatus.ASSIGNED, plan.getResults().get(0).status());
        assertEquals(OrderStatus.UNPLACED, plan.getResults().get(1).status());
        assertNotNull(plan.getResults().get(1).reason());
        assertEquals(1, plan.getRoutes().get(0).getStops().size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"no-vehicle", "unavailable", "no-window", "wrong-store", "short-window", "missing-store"})
    void impossibleAssignmentsAreReportedWithoutInventingRoutes(String scenario) throws Exception {
        InitializationData data = dataset(10, "09:00", "10:00");
        switch (scenario) {
            case "no-vehicle" -> data.setVehicles(List.of());
            case "unavailable" -> data.getVehicles().get(0).setAvailable(false);
            case "no-window" -> data.setTimeWindows(List.of());
            case "wrong-store" -> data.getTimeWindows().get(0).setStoreId("OTHER");
            case "short-window" -> data.getTimeWindows().get(0).setEnd("09:15");
            case "missing-store" -> data.setStores(List.of());
        }
        DeliveryPlan plan = schedule(data);
        assertEquals("UNPLACED", plan.getStatus());
        assertTrue(plan.getRoutes().isEmpty());
        assertEquals(OrderStatus.UNPLACED, plan.getResults().get(0).status());
        assertNotNull(plan.getResults().get(0).reason());
    }

    @Test
    void emptyDatasetProducesEmptyDraft() throws Exception {
        InitializationData data = dataset(10, "09:00", "10:00");
        data.setOrders(List.of());
        DeliveryPlan plan = schedule(data);
        assertEquals("DRAFT", plan.getStatus());
        assertTrue(plan.getResults().isEmpty());
        assertTrue(plan.getRoutes().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"refuse", "drop-confirm"})
    void rollsBackReservationAfterRefusalOrTimeoutAndUsesAlternativeWindow(String mode) throws Exception {
        InitializationData data = dataset(10, "09:00", "10:00");
        data.getTimeWindows().get(0).setId("B");
        TimeWindow rejected = window("A", "S", "09:00", "10:00");
        agents.add("window-refuser");
        container.createNewAgent("window-refuser", RefusingWindow.class.getName(), new Object[]{rejected, mode}).start();
        assertEquals("READY", barrier(List.of(new AgentRegistrationData("window-refuser", "TIME_WINDOW",
                AgentType.TIME_WINDOW.getServiceType())), 3000).get(5, TimeUnit.SECONDS));
        DeliveryPlan plan = schedule(data);
        assertEquals("DRAFT", plan.getStatus());
        assertEquals("B", plan.getResults().get(0).assignment().timeWindowId());
        // Вместимость равна заказу: B невозможно без освобождения удержанной/подтверждённой брони A.
        assertEquals(1, plan.getRoutes().get(0).getStops().size());
    }

    @Test
    void findsResourceBeyondFirstTenDfResults() throws Exception {
        InitializationData data = dataset(10, "09:00", "10:00");
        List<Vehicle> vehicles = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            Vehicle vehicle = new Vehicle();
            vehicle.setId("V" + i); vehicle.setCapacity(10); vehicle.setAvailable(i == 11);
            vehicles.add(vehicle);
        }
        data.setVehicles(vehicles);
        DeliveryPlan plan = schedule(data);
        assertEquals("V11", plan.getResults().get(0).assignment().vehicleId());
    }

    @Test
    void uncertainRollbackFailsPlanningInsteadOfReportingUnplacedSuccess() throws Exception {
        InitializationData data = dataset(10, "09:00", "10:00");
        data.getTimeWindows().get(0).setId("B");
        start("window-refuser", RefusingWindow.class, window("A", "S", "09:00", "10:00"), "drop-release");
        assertEquals("READY", barrier(List.of(new AgentRegistrationData("window-refuser", "TIME_WINDOW",
                AgentType.TIME_WINDOW.getServiceType())), 3000).get(5, TimeUnit.SECONDS));
        var exception = assertThrows(java.util.concurrent.ExecutionException.class, () -> schedule(data));
        assertTrue(exception.getCause().getMessage().contains("откат"), exception.toString());
    }

    @Test
    void repeatedPlanningReturnsSameConfirmedAssignment() throws Exception {
        DeliveryPlan plan = schedule(dataset(10, "09:00", "10:00"));
        CompletableFuture<ACLMessage> response = new CompletableFuture<>();
        start(unique(), RequestAgent.class, "order-O", MessageTypes.SCHEDULE_ORDER,
                (Consumer<ACLMessage>) message -> {}, response, new PlanningOptions(30));
        ACLMessage reply = response.get(5, TimeUnit.SECONDS);
        assertEquals(ACLMessage.INFORM, reply.getPerformative());
        assertEquals(plan.getResults().get(0), MESSAGES.readContent(reply, OrderPlanningResult.class));
        CompletableFuture<ACLMessage> changed = new CompletableFuture<>();
        start(unique(), RequestAgent.class, "order-O", MessageTypes.SCHEDULE_ORDER,
                (Consumer<ACLMessage>) message -> {}, changed, new PlanningOptions(15));
        assertEquals(ACLMessage.REFUSE, changed.get(5, TimeUnit.SECONDS).getPerformative());
    }

    @Test
    void concurrentRequestsCannotOverbookVehicle() throws Exception {
        Vehicle vehicle = new Vehicle(); vehicle.setId("V"); vehicle.setCapacity(10); vehicle.setAvailable(true);
        String target = unique();
        start(target, VehicleAgent.class, vehicle);
        List<CompletableFuture<ACLMessage>> responses = new ArrayList<>();
        for (String id : List.of("a", "b")) {
            CompletableFuture<ACLMessage> response = new CompletableFuture<>();
            responses.add(response);
            start(unique(), RequestAgent.class, target, MessageTypes.RESERVE_VEHICLE,
                    (Consumer<ACLMessage>) message -> {}, response,
                    new DeliveryAssignment(id, id, "S", "V", "TW", 6, 540, 570));
        }
        List<Integer> performatives = new ArrayList<>();
        for (var response : responses) performatives.add(response.get(5, TimeUnit.SECONDS).getPerformative());
        assertEquals(1, performatives.stream().filter(p -> p == ACLMessage.INFORM).count());
        assertEquals(1, performatives.stream().filter(p -> p == ACLMessage.REFUSE).count());
    }

    @Test
    void demoJsonBuildsDraftPlanThroughActualInitializationService() throws Exception {
        agents.addAll(List.of("store-S001", "order-O001", "vehicle-V001", "time-window-TW001", "optimizer-main"));
        CompletableFuture<DeliveryPlan> completed = new CompletableFuture<>();
        CompletableFuture<java.nio.file.Path> reportSaved = new CompletableFuture<>();
        start(unique(), JsonPlanningDispatcher.class, completed, reportSaved);
        DeliveryPlan plan = completed.get(20, TimeUnit.SECONDS);
        assertEquals("DRAFT", plan.getStatus());
        assertTrue(plan.getValidationReport().isValid());
        assertEquals("O001", plan.getResults().get(0).orderId());
        assertEquals("V001", plan.getRoutes().get(0).getVehicleId());
        assertEquals(540, plan.getResults().get(0).assignment().startMinute());
        assertEquals(570, plan.getResults().get(0).assignment().endMinute());
        java.nio.file.Path report = reportSaved.get(5, TimeUnit.SECONDS);
        assertNotNull(report);
        var snapshot = new com.fasterxml.jackson.databind.ObjectMapper().readValue(report.resolve("plan.json").toFile(),
                com.delivery.dto.export.ReportSnapshot.class);
        assertEquals(plan.getResults(), snapshot.plan().getResults());
        try (var workbook = org.apache.poi.ss.usermodel.WorkbookFactory.create(report.resolve("delivery-plan.xlsx").toFile())) {
            assertEquals("O001", workbook.getSheet("Назначения").getRow(4).getCell(0).getStringCellValue());
            assertEquals(15, workbook.getSheet("Назначения").getRow(4).getCell(6).getNumericCellValue());
        }
        String sampleDirectory = System.getProperty("delivery.sampleOutput");
        if (sampleDirectory != null) {
            java.nio.file.Path sample = java.nio.file.Path.of(sampleDirectory);
            java.nio.file.Files.createDirectories(sample);
            try (var files = java.nio.file.Files.list(report)) {
                for (var file : files.toList()) java.nio.file.Files.copy(file, sample.resolve(file.getFileName()));
            }
        }
    }

    public static class JsonPlanningDispatcher extends DispatcherAgent {
        @Override @SuppressWarnings("unchecked")
        protected void onPlanReady(DeliveryPlan plan) {
            super.onPlanReady(plan);
            if (getArguments().length > 1) ((CompletableFuture<java.nio.file.Path>) getArguments()[1]).complete(getExportedReportDirectory());
            ((CompletableFuture<DeliveryPlan>) getArguments()[0]).complete(plan);
        }
    }

    @Test
    void dispatcherReturnsInvalidPlanForReplanningWithStructuredReasons() throws Exception {
        InitializationData data = dataset(10, "09:00", "10:00");
        agents.addAll(List.of("store-S", "order-O", "vehicle-V", "time-window-TW", "optimizer-main"));
        CompletableFuture<DeliveryPlan> completed = new CompletableFuture<>();
        start(unique(), TamperingDispatcher.class, data, completed);
        DeliveryPlan plan = completed.get(20, TimeUnit.SECONDS);
        assertEquals("REQUIRES_REPLANNING", plan.getStatus());
        assertFalse(plan.getValidationReport().isValid());
        assertTrue(plan.getValidationReport().violations().stream().anyMatch(v ->
                v.code() == com.delivery.dto.validation.ConstraintCode.MISSING_ROUTE_STOP));
    }

    public static class TamperingDispatcher extends PlanningDispatcher {
        @Override protected void onDraftPlanReady(DeliveryPlan plan) {
            plan.setRoutes(List.of()); // Подмена готового расписания до независимой проверки.
            super.onDraftPlanReady(plan);
            if (getReplanningRequest() == null) throw new AssertionError("Нет запроса переразмещения");
        }
    }

    @Test
    void optimizerImprovesPlanAndActuallyRebooksBothVehicles() throws Exception {
        InitializationData data = optimizationDataset();
        DeliveryPlan plan = schedule(data);
        var report = plan.getOptimizationReport();
        assertNotNull(report);
        assertTrue(report.applied(), report.toString());
        assertTrue(report.finalScore().compareTo(report.initialScore()) < 0);
        assertEquals(2, plan.getRoutes().size());
        for (String vehicle : List.of("V1", "V2")) {
            ACLMessage reply = request("vehicle-" + vehicle, MessageTypes.FIND_VEHICLE, message -> {});
            VehicleOffer offer = MESSAGES.readContent(reply, VehicleOffer.class);
            assertEquals(5, offer.remainingCapacity());
            assertEquals(1, offer.occupied().size());
        }
        for (OrderPlanningResult expected : plan.getResults()) {
            CompletableFuture<ACLMessage> response = new CompletableFuture<>();
            start(unique(), RequestAgent.class, "order-" + expected.orderId(), MessageTypes.SCHEDULE_ORDER,
                    (Consumer<ACLMessage>) message -> {}, response, new PlanningOptions(30));
            assertEquals(expected, MESSAGES.readContent(response.get(5, TimeUnit.SECONDS), OrderPlanningResult.class));
        }
    }

    @Test
    void failedImprovedAssignmentRestoresOriginalLiveReservations() throws Exception {
        InitializationData data = optimizationDataset();
        DeliveryPlan plan = controlledSchedule(data, "apply-fails");
        assertEquals("DRAFT", plan.getStatus());
        assertFalse(plan.getOptimizationReport().applied());
        assertEquals("APPLY_FAILED_RESTORED", plan.getOptimizationReport().stopReason());
        assertEquals(1, plan.getRoutes().size());
        assertEquals("V1", plan.getRoutes().get(0).getVehicleId());
        assertEquals(0, MESSAGES.readContent(request("vehicle-V1", MessageTypes.FIND_VEHICLE, m -> {}), VehicleOffer.class).remainingCapacity());
        assertEquals(10, MESSAGES.readContent(request("vehicle-V2", MessageTypes.FIND_VEHICLE, m -> {}), VehicleOffer.class).remainingCapacity());
    }

    @Test
    void uncertainInitialReleaseStopsReplacement() throws Exception {
        var exception = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> controlledSchedule(optimizationDataset(), "release-fails"));
        assertTrue(exception.getCause().getMessage().contains("освобождение"), exception.toString());
        assertEquals(10, MESSAGES.readContent(request("vehicle-V2", MessageTypes.FIND_VEHICLE, m -> {}), VehicleOffer.class).remainingCapacity());
    }

    @Test
    void repairsOneInvalidDraftAfterReleasingItsOriginalBookings() throws Exception {
        InitializationData data = dataset(10, "09:00", "10:00");
        agents.addAll(List.of("store-S", "order-O", "vehicle-V", "time-window-TW", "optimizer-main"));
        CompletableFuture<DeliveryPlan> completed = new CompletableFuture<>();
        start(unique(), OnceTamperingDispatcher.class, data, completed);
        DeliveryPlan plan = completed.get(20, TimeUnit.SECONDS);
        assertEquals("DRAFT", plan.getStatus());
        assertTrue(plan.getValidationReport().isValid());
        assertEquals(1, plan.getRoutes().size());
        assertEquals(0, MESSAGES.readContent(request("vehicle-V", MessageTypes.FIND_VEHICLE, m -> {}), VehicleOffer.class).remainingCapacity());
    }

    @Test
    void anotherClientCannotResetManagedOrder() throws Exception {
        DeliveryPlan plan = schedule(dataset(10, "09:00", "10:00"));
        CompletableFuture<ACLMessage> response = new CompletableFuture<>();
        start(unique(), RequestAgent.class, "order-O", MessageTypes.RESET_ORDER, (Consumer<ACLMessage>) m -> {}, response,
                new ResetOrderRequest("external-reset"));
        assertEquals(ACLMessage.REFUSE, response.get(5, TimeUnit.SECONDS).getPerformative());
        assertEquals(0, MESSAGES.readContent(request("vehicle-V", MessageTypes.FIND_VEHICLE, m -> {}), VehicleOffer.class).remainingCapacity());
        assertEquals("DRAFT", plan.getStatus());
    }

    private InitializationData optimizationDataset() {
        InitializationData data = dataset(10, "09:00", "11:00");
        Vehicle first = data.getVehicles().get(0); first.setId("V1");
        Vehicle second = new Vehicle(); second.setId("V2"); second.setCapacity(10); second.setAvailable(true);
        data.setVehicles(List.of(first, second));
        data.setOrders(List.of(order("A", 5, 1, "S"), order("B", 5, 1, "S")));
        return data;
    }

    private DeliveryPlan controlledSchedule(InitializationData data, String mode) throws Exception {
        agents.addAll(List.of("store-S", "order-A", "order-B", "vehicle-V1", "vehicle-V2", "time-window-TW", "optimizer-main"));
        CompletableFuture<DeliveryPlan> completed = new CompletableFuture<>();
        start(unique(), ControlledVehicleDispatcher.class, data, completed, mode);
        return completed.get(20, TimeUnit.SECONDS);
    }

    public static class OnceTamperingDispatcher extends PlanningDispatcher {
        private boolean tampered;
        @Override protected void onDraftPlanReady(DeliveryPlan plan) {
            if (!tampered) { tampered = true; plan.setRoutes(List.of()); }
            super.onDraftPlanReady(plan);
        }
        @Override protected void onPlanReady(DeliveryPlan plan) {
            if (getReplanningRequest() != null) throw new AssertionError("Запрос переразмещения не закрыт");
            super.onPlanReady(plan);
        }
    }

    public static class ControlledVehicleDispatcher extends PlanningDispatcher {
        @Override protected List<AgentRegistrationData> initializeAgents() throws Exception {
            InitializationData original = (InitializationData) getArguments()[0];
            String mode = (String) getArguments()[2];
            rememberInitializationData(original);
            InitializationData creation = new com.fasterxml.jackson.databind.ObjectMapper().convertValue(original, InitializationData.class);
            String targetId = "release-fails".equals(mode) ? "V1" : "V2";
            Vehicle target = creation.getVehicles().stream().filter(v -> targetId.equals(v.getId())).findFirst().orElseThrow();
            creation.setVehicles(creation.getVehicles().stream().filter(v -> !targetId.equals(v.getId())).toList());
            List<AgentRegistrationData> registry = new ArrayList<>(new AgentFactory().createAgents(getContainerController(), creation));
            String name = "vehicle-" + targetId;
            getContainerController().createNewAgent(name, ControlledVehicle.class.getName(), new Object[]{target, mode}).start();
            registry.add(new AgentRegistrationData(name, "VEHICLE", AgentType.VEHICLE.getServiceType()));
            return registry;
        }
    }

    public static class ControlledVehicle extends VehicleAgent {
        @Override protected boolean handleRequest(ACLMessage request) {
            String mode = (String) getArguments()[1];
            if (("apply-fails".equals(mode) && MessageTypes.RESERVE_VEHICLE.equals(request.getOntology()))
                    || ("release-fails".equals(mode) && MessageTypes.RELEASE_RESERVATION.equals(request.getOntology()))) {
                throw new RequestRefusedException("Проверяем отказ изменения ресурса.");
            }
            return super.handleRequest(request);
        }
    }

    @Test
    void duplicateResetDoesNotEraseReappliedAssignment() throws Exception {
        InitializationData data = dataset(10, "09:00", "10:00");
        agents.addAll(List.of("store-S", "order-O", "vehicle-V", "time-window-TW", "optimizer-main"));
        CompletableFuture<DeliveryPlan> completed = new CompletableFuture<>();
        start(unique(), ResetReplayDispatcher.class, data, completed);
        assertEquals("DRAFT", completed.get(20, TimeUnit.SECONDS).getStatus());
    }

    public static class ResetReplayDispatcher extends PlanningDispatcher {
        @Override protected void onPlanReady(DeliveryPlan plan) {
            ResetOrderRequest reset = new ResetOrderRequest("replayed-reset");
            OrderPlanningResult original = plan.getResults().get(0);
            rpc("order-O", MessageTypes.RESET_ORDER, reset, first -> {
                rpc("order-O", MessageTypes.APPLY_ORDER_RESULT, new ApplyOrderRequest(original, new PlanningOptions(30)), applied -> {
                    assertEquals(original, messages.readContent(applied, OrderPlanningResult.class));
                    rpc("order-O", MessageTypes.RESET_ORDER, reset, duplicate -> {
                        rpc("vehicle-V", MessageTypes.FIND_VEHICLE, Map.of(), snapshot -> {
                            VehicleOffer offer = messages.readContent(snapshot, VehicleOffer.class);
                            assertEquals(0, offer.remainingCapacity());
                            assertEquals(1, offer.occupied().size());
                            super.onPlanReady(plan);
                        });
                    });
                });
            });
        }
        @SuppressWarnings("unchecked")
        private void rpc(String target, String type, Object payload, Consumer<ACLMessage> next) {
            CompletableFuture<DeliveryPlan> completed = (CompletableFuture<DeliveryPlan>) getArguments()[1];
            addBehaviour(new AclRequestBehaviour(this, new AID(target, AID.ISLOCALNAME), type, payload, 4000, reply -> {
                try {
                    assertEquals(ACLMessage.INFORM, reply.getPerformative());
                    next.accept(reply);
                } catch (Throwable failure) { completed.completeExceptionally(failure); }
            }, reason -> completed.completeExceptionally(new IllegalStateException(reason))));
        }
    }

    @Test
    void failedExportLeavesComputedPlanAvailableWithSeparateExportError() throws Exception {
        InitializationData data = dataset(10, "09:00", "10:00");
        agents.addAll(List.of("store-S", "order-O", "vehicle-V", "time-window-TW", "optimizer-main"));
        CompletableFuture<DeliveryPlan> completed = new CompletableFuture<>();
        CompletableFuture<Boolean> exportFailed = new CompletableFuture<>();
        start(unique(), BlockedReportDispatcher.class, data, completed, exportFailed);
        DeliveryPlan plan = completed.get(20, TimeUnit.SECONDS);
        assertEquals("DRAFT", plan.getStatus());
        assertTrue(plan.getValidationReport().isValid());
        assertTrue(exportFailed.get(5, TimeUnit.SECONDS));
    }

    public static class BlockedReportDispatcher extends PlanningDispatcher {
        @Override protected java.nio.file.Path getReportOutputDirectory() {
            return java.nio.file.Path.of("data/input/delivery-data.json"); // Файл не может быть каталогом отчёта.
        }
        @Override @SuppressWarnings("unchecked")
        protected void onPlanReady(DeliveryPlan plan) {
            super.onPlanReady(plan);
            ((CompletableFuture<Boolean>) getArguments()[2]).complete(
                    getExportError() != null && getExportedReportDirectory() == null);
        }
    }

    @Test
    void runsExcelInputThroughInitializationPlanningAndExport() throws Exception {
        agents.addAll(List.of("store-S001", "order-O001", "vehicle-V001", "time-window-TW001", "optimizer-main"));
        String previous = System.getProperty("delivery.input");
        try {
            System.setProperty("delivery.input", "data/input/delivery-data.xlsx");
            CompletableFuture<DeliveryPlan> completed = new CompletableFuture<>();
            start(unique(), JsonPlanningDispatcher.class, completed);
            DeliveryPlan plan = completed.get(20, TimeUnit.SECONDS);
            assertEquals("DRAFT", plan.getStatus());
            assertTrue(plan.getValidationReport().isValid());
            assertEquals("O001", plan.getResults().get(0).orderId());
            assertEquals(15, plan.getResults().get(0).assignment().quantity());
        } finally {
            if (previous == null) System.clearProperty("delivery.input"); else System.setProperty("delivery.input", previous);
        }
    }

    @Test
    void invalidInputStopsBeforeAnyDomainAgentIsCreated() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var root = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(java.nio.file.Path.of("data/input/delivery-data.json").toFile());
        ((com.fasterxml.jackson.databind.node.ObjectNode) root.withArray("orders").get(0)).put("storeId", "MISSING");
        var path = reportRoot.resolve("invalid-input.json"); mapper.writeValue(path.toFile(), root);
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        start(unique(), InvalidInitializationProbe.class, path, result);
        assertTrue(result.get(10, TimeUnit.SECONDS));
    }

    @Test
    void partialAgentCreationFailureRollsBackOnlyNewAgents() throws Exception {
        start("optimizer-main", FaultAgent.class, "silent"); // Чужое имя блокирует последний шаг фабрики.
        for (String name : List.of("store-S001", "order-O001", "vehicle-V001", "time-window-TW001")) agents.add(name);
        CompletableFuture<Boolean> failed = new CompletableFuture<>();
        start(unique(), FailingBatchProbe.class, failed);
        assertTrue(failed.get(10, TimeUnit.SECONDS));
        for (String name : List.of("store-S001", "order-O001", "vehicle-V001", "time-window-TW001")) {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (true) {
                try { container.getAgent(name); }
                catch (jade.wrapper.ControllerException removed) { break; }
                assertTrue(System.nanoTime() < deadline, "Остался агент неудачной попытки: " + name);
                Thread.sleep(10);
            }
        }
        assertNotNull(container.getAgent("optimizer-main"));
        CompletableFuture<List<Integer>> discovered = new CompletableFuture<>();
        start(unique(), DirectoryProbe.class, discovered);
        assertEquals(List.of(0, 0, 0, 0, 0), discovered.get(5, TimeUnit.SECONDS));
    }

    public static class InvalidInitializationProbe extends Agent {
        @Override @SuppressWarnings("unchecked") protected void setup() {
            CompletableFuture<Boolean> result = (CompletableFuture<Boolean>) getArguments()[1];
            try {
                new com.delivery.services.initialization.InitializationService(getContainerController())
                        .initialize((java.nio.file.Path) getArguments()[0]);
                result.complete(false);
            } catch (com.delivery.io.InputValidationException exception) {
                try {
                    boolean empty = true;
                    for (AgentType type : List.of(AgentType.STORE, AgentType.ORDER, AgentType.VEHICLE, AgentType.TIME_WINDOW, AgentType.OPTIMIZER)) {
                        empty &= new AgentDirectoryService().search(this, type).isEmpty();
                    }
                    result.complete(empty && exception.getIssues().stream().anyMatch(i -> i.code().equals("UNKNOWN_STORE")));
                } catch (Exception failure) { result.completeExceptionally(failure); }
            } catch (Exception failure) { result.completeExceptionally(failure); }
            doDelete();
        }
    }

    public static class FailingBatchProbe extends Agent {
        @Override @SuppressWarnings("unchecked") protected void setup() {
            CompletableFuture<Boolean> result = (CompletableFuture<Boolean>) getArguments()[0];
            try {
                var data = new com.delivery.io.InputDataLoader().load(java.nio.file.Path.of("data/input/delivery-data.json"));
                new AgentFactory().createAgents(getContainerController(), data);
                result.complete(false);
            } catch (jade.wrapper.StaleProxyException expected) { result.complete(true); }
            catch (Exception failure) { result.completeExceptionally(failure); }
            doDelete();
        }
    }

    @ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(ints = {50, 250})
    void schedulesLargerAgentGroups(int size) throws Exception {
        InitializationData data = dataset(size, "00:00", "24:00");
        List<Order> orders = new ArrayList<>();
        for (int i = 0; i < size; i++) orders.add(order("L" + i, 1, 1, "S"));
        data.setOrders(orders);
        String previous = System.getProperty("delivery.serviceMinutes");
        try {
            System.setProperty("delivery.serviceMinutes", "1");
            DeliveryPlan plan = schedule(data);
            assertEquals(size, plan.getResults().size());
            assertTrue(plan.getResults().stream().allMatch(r -> r.assignment() != null));
            assertEquals(size, plan.getRoutes().get(0).getStops().size());
        } finally {
            if (previous == null) System.clearProperty("delivery.serviceMinutes"); else System.setProperty("delivery.serviceMinutes", previous);
        }
    }

    @Test void repeatedInitializationPreservesRunningGroupAndWorksAfterStop() throws Exception {
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        agents.addAll(List.of("store-S001", "order-O001", "vehicle-V001", "time-window-TW001", "optimizer-main"));
        start(unique(), ReinitializationProbe.class, result);
        assertTrue(result.get(10, TimeUnit.SECONDS));
        for (String name : List.of("store-S001", "order-O001", "vehicle-V001", "time-window-TW001", "optimizer-main")) {
            container.getAgent(name).kill();
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (true) {
                try { container.getAgent(name); }
                catch (jade.wrapper.ControllerException gone) { break; }
                assertTrue(System.nanoTime() < end); Thread.sleep(10);
            }
        }
        CompletableFuture<DeliveryPlan> completed = new CompletableFuture<>();
        start(unique(), JsonPlanningDispatcher.class, completed);
        assertEquals("DRAFT", completed.get(20, TimeUnit.SECONDS).getStatus());
    }
    public static class ReinitializationProbe extends Agent {
        @Override @SuppressWarnings("unchecked") protected void setup() {
            CompletableFuture<Boolean> result = (CompletableFuture<Boolean>) getArguments()[0];
            try {
                var initialization = new com.delivery.services.initialization.InitializationService(getContainerController());
                var first = initialization.initialize();
                try { initialization.initialize(); result.complete(false); }
                catch (jade.wrapper.StaleProxyException expected) {
                    boolean intact = true;
                    for (var agent : first) intact &= getContainerController().getAgent(agent.getLocalName()) != null;
                    result.complete(intact);
                }
            } catch (Exception exception) { result.completeExceptionally(exception); }
            doDelete();
        }
    }

    @Test void readinessTimeoutStopsOwnedGroupBeforePlanning() throws Exception {
        InitializationData data = dataset(10, "09:00", "10:00");
        agents.addAll(List.of("store-S", "order-O", "vehicle-V", "time-window-TW", "optimizer-main", "silent-startup"));
        CompletableFuture<String> failure = new CompletableFuture<>();
        start(unique(), StartupTimeoutDispatcher.class, data, failure);
        assertTrue(failure.get(10, TimeUnit.SECONDS).contains("Тайм-аут"));
        for (String name : List.of("store-S", "order-O", "vehicle-V", "time-window-TW", "optimizer-main", "silent-startup")) {
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (true) {
                try { container.getAgent(name); }
                catch (jade.wrapper.ControllerException gone) { break; }
                assertTrue(System.nanoTime() < end); Thread.sleep(10);
            }
        }
    }
    public static class StartupTimeoutDispatcher extends DispatcherAgent {
        @Override protected long getReadinessTimeoutMillis() { return 500; }
        @Override protected List<AgentRegistrationData> initializeAgents() throws Exception {
            InitializationData data = (InitializationData) getArguments()[0]; rememberInitializationData(data);
            var registry = new ArrayList<>(new AgentFactory().createAgents(getContainerController(), data));
            getContainerController().createNewAgent("silent-startup", FaultAgent.class.getName(), new Object[]{"silent"}).start();
            registry.add(new AgentRegistrationData("silent-startup", "VEHICLE", AgentType.VEHICLE.getServiceType()));
            return registry;
        }
        @Override @SuppressWarnings("unchecked") protected void onReadinessFailed(String reason) {
            super.onReadinessFailed(reason);
            if (getDraftPlan() != null || isReadyForPlanning()) throw new AssertionError("Планирование не остановлено");
            ((CompletableFuture<String>) getArguments()[1]).complete(getInitializationError());
        }
    }

    @ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void accountsForTravelBetweenDifferentStores(boolean enoughTime) throws Exception {
        var data = dataset(10, "09:00", "10:00");
        data.getStores().get(0).setId("A");
        Store second = new Store(); second.setId("B"); second.setName("Второй"); second.setLongitude(1);
        data.setStores(List.of(data.getStores().get(0), second));
        data.setOrders(List.of(order("A", 5, 2, "A"), order("B", 5, 1, "B")));
        data.setTimeWindows(List.of(window("WA", "A", "09:00", "10:00"), window("WB", "B", "09:00", enoughTime ? "18:00" : "10:30")));
        String previous = System.getProperty("delivery.averageSpeedKmh");
        try {
            System.setProperty("delivery.averageSpeedKmh", "60");
            var plan = schedule(data);
            var result = plan.getResults().stream().filter(r -> r.orderId().equals("B")).findFirst().orElseThrow();
            if (enoughTime) { assertEquals("DRAFT", plan.getStatus()); assertEquals(682, result.assignment().startMinute()); }
            else { assertEquals("PARTIAL", plan.getStatus()); assertNull(result.assignment()); }
        } finally { if (previous == null) System.clearProperty("delivery.averageSpeedKmh"); else System.setProperty("delivery.averageSpeedKmh", previous); }
    }

    @Test void concurrentVehiclesCannotReserveSameReceivingWindow() throws Exception {
        String target = unique(); start(target, TimeWindowAgent.class, window("TW", "S", "09:00", "10:00"));
        List<CompletableFuture<ACLMessage>> replies = new ArrayList<>();
        for (String id : List.of("A", "B")) {
            CompletableFuture<ACLMessage> reply = new CompletableFuture<>(); replies.add(reply);
            start(unique(), RequestAgent.class, target, MessageTypes.RESERVE_TIME_WINDOW,
                    (Consumer<ACLMessage>) m -> {}, reply,
                    new DeliveryAssignment(id, id, "S", id, "TW", 1, 540, 570));
        }
        List<Integer> results = new ArrayList<>();
        for (var reply : replies) results.add(reply.get(5, TimeUnit.SECONDS).getPerformative());
        assertEquals(1, results.stream().filter(code -> code == ACLMessage.INFORM).count());
        assertEquals(1, results.stream().filter(code -> code == ACLMessage.REFUSE).count());
    }

    private InitializationData dataset(double capacity, String start, String end) {
        InitializationData data = new InitializationData();
        Store store = new Store(); store.setId("S"); store.setName("Магазин");
        Vehicle vehicle = new Vehicle(); vehicle.setId("V"); vehicle.setCapacity(capacity); vehicle.setAvailable(true);
        data.setStores(List.of(store)); data.setVehicles(List.of(vehicle));
        data.setTimeWindows(List.of(window("TW", "S", start, end)));
        data.setOrders(List.of(order("O", 10, 1, "S")));
        return data;
    }

    private Order order(String id, int quantity, int priority, String storeId) {
        Order order = new Order(); order.setId(id); order.setQuantity(quantity); order.setPriority(priority); order.setStoreId(storeId);
        return order;
    }

    private TimeWindow window(String id, String storeId, String start, String end) {
        TimeWindow window = new TimeWindow(); window.setId(id); window.setStoreId(storeId); window.setStart(start); window.setEnd(end);
        return window;
    }

    private DeliveryPlan schedule(InitializationData data) throws Exception {
        for (Store store : data.getStores()) agents.add("store-" + store.getId());
        for (Order order : data.getOrders()) agents.add("order-" + order.getId());
        for (Vehicle vehicle : data.getVehicles()) agents.add("vehicle-" + vehicle.getId());
        for (TimeWindow window : data.getTimeWindows()) agents.add("time-window-" + window.getId());
        agents.add("optimizer-main");
        CompletableFuture<DeliveryPlan> completed = new CompletableFuture<>();
        start(unique(), PlanningDispatcher.class, data, completed);
        DeliveryPlan plan = completed.get(20, TimeUnit.SECONDS);
        assertNotNull(plan.getValidationReport());
        assertTrue(plan.getValidationReport().isValid(), plan.getValidationReport().toString());
        return plan;
    }

    public static class PlanningDispatcher extends DispatcherAgent {
        @Override protected List<AgentRegistrationData> initializeAgents() throws Exception {
            InitializationData data = (InitializationData) getArguments()[0];
            rememberInitializationData(data);
            return new AgentFactory().createAgents(getContainerController(), data);
        }
        @Override @SuppressWarnings("unchecked")
        protected void onPlanReady(DeliveryPlan plan) {
            super.onPlanReady(plan);
            ((CompletableFuture<DeliveryPlan>) getArguments()[1]).complete(plan);
        }
        @Override @SuppressWarnings("unchecked")
        protected void onSchedulingFailed(String reason) {
            super.onSchedulingFailed(reason);
            ((CompletableFuture<DeliveryPlan>) getArguments()[1]).completeExceptionally(new IllegalStateException(reason));
        }
    }

    public static class RefusingWindow extends TimeWindowAgent {
        @Override protected boolean handleRequest(ACLMessage request) {
            String mode = (String) getArguments()[1];
            if ("refuse".equals(mode) && MessageTypes.RESERVE_TIME_WINDOW.equals(request.getOntology())) {
                throw new RequestRefusedException("Проверяем отказ резервирования.");
            }
            if (!"refuse".equals(mode) && MessageTypes.CONFIRM_RESERVATION.equals(request.getOntology())) {
                return true; // Потерян ответ: автомобиль уже подтвердил бронь, окно ещё удерживается.
            }
            if ("drop-release".equals(mode) && MessageTypes.RELEASE_RESERVATION.equals(request.getOntology())) {
                return true;
            }
            return super.handleRequest(request);
        }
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
                    (String) getArguments()[1], getArguments().length > 4 ? getArguments()[4] : Map.of(), 3000);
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
