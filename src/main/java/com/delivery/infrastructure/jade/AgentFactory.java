package com.delivery.infrastructure.jade;

import com.delivery.agents.optimizer.OptimizerAgent;
import com.delivery.agents.order.OrderAgent;
import com.delivery.agents.store.StoreAgent;
import com.delivery.agents.timewindow.TimeWindowAgent;
import com.delivery.agents.vehicle.VehicleAgent;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.model.Order;
import com.delivery.domain.model.Store;
import com.delivery.domain.model.TimeWindow;
import com.delivery.domain.model.Vehicle;
import com.delivery.dto.AgentRegistrationData;
import com.delivery.dto.InitializationData;
import jade.wrapper.AgentController;
import jade.wrapper.ContainerController;
import jade.wrapper.StaleProxyException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Фабрика создания агентов системы доставки с поддержкой отката при сбое.
 */
public class AgentFactory {
    private final String suffix;

    public AgentFactory() {
        suffix = "";
    }

    // GUI keeps one optimizer and replaces only the agents for the current dataset.
    public AgentFactory(long revision) {
        suffix = "-run" + revision;
    }


    public List<AgentRegistrationData> createAgents(
            ContainerController container,
            InitializationData data
    ) throws StaleProxyException {

        if (container == null) {
            throw new IllegalArgumentException("JADE container не должен быть null.");
        }
        if (data == null) {
            throw new IllegalArgumentException("InitializationData не должен быть null.");
        }

        validateData(data);

        List<AgentRegistrationData> registrations = new ArrayList<>();
        List<AgentController> startedControllers = new ArrayList<>();

        try {
            for (Store store : safeList(data.getStores())) {
                registrations.add(createAgent(
                        container, startedControllers, "store", store.getId(),
                        StoreAgent.class, store, AgentType.STORE
                ));
            }

            for (Order order : safeList(data.getOrders())) {
                registrations.add(createAgent(
                        container, startedControllers, "order", order.getId(),
                        OrderAgent.class, order, AgentType.ORDER
                ));
            }

            for (Vehicle vehicle : safeList(data.getVehicles())) {
                registrations.add(createAgent(
                        container, startedControllers, "vehicle", vehicle.getId(),
                        VehicleAgent.class, vehicle, AgentType.VEHICLE
                ));
            }

            for (TimeWindow timeWindow : safeList(data.getTimeWindows())) {
                registrations.add(createAgent(
                        container, startedControllers, "time-window", timeWindow.getId(),
                        TimeWindowAgent.class, timeWindow, AgentType.TIME_WINDOW
                ));
            }

            if (suffix.isEmpty()) {
                registrations.add(createAgent(
                        container, startedControllers, "optimizer", "main",
                        OptimizerAgent.class, null, AgentType.OPTIMIZER
                ));
            }

            return registrations;

        } catch (Exception ex) {
            rollbackStartedAgents(startedControllers);
            if (ex instanceof StaleProxyException staleEx) {
                throw staleEx;
            }
            if (ex instanceof RuntimeException runtimeEx) {
                throw runtimeEx;
            }
            throw new IllegalStateException("Ошибка при создании агентов, выполнен откат.", ex);
        }
    }

    private <T> AgentRegistrationData createAgent(
            ContainerController container,
            List<AgentController> startedControllers,
            String prefix,
            String id,
            Class<?> agentClass,
            T argument,
            AgentType type
    ) throws StaleProxyException {

        String localName = buildLocalName(prefix, id);
        Object[] arguments = argument == null ? new Object[0] : new Object[]{argument, suffix};

        AgentController controller = container.createNewAgent(
                localName,
                agentClass.getName(),
                arguments
        );
        startedControllers.add(controller);
        controller.start();

        System.out.println("[AgentFactory] Started: " + localName);

        return new AgentRegistrationData(
                localName,
                type.name(),
                type.getServiceType()
        );
    }

    public AgentRegistrationData addRental(ContainerController container, Vehicle vehicle) throws StaleProxyException {
        return createAgent(container, new ArrayList<>(), "vehicle", vehicle.getId(),
                VehicleAgent.class, vehicle, AgentType.VEHICLE);
    }

    private void rollbackStartedAgents(List<AgentController> controllers) {
        for (int i = controllers.size() - 1; i >= 0; i--) {
            AgentController controller = controllers.get(i);
            try {
                System.err.println("[AgentFactory] Rolling back agent: " + controller.getName());
                controller.kill();
            } catch (Exception ignored) {
                // Игнорируем ошибку остановки при откате уже удалённого агента
            }
        }
    }

    public String buildLocalName(String prefix, String id) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("ID агента не должен быть пустым.");
        }
        String safeId = id.trim().replaceAll("[^a-zA-Z0-9_.-]", "_");
        return prefix + "-" + safeId + suffix;
    }

    private void validateData(InitializationData data) {
        Set<String> names = new HashSet<>();
        validateIds(safeList(data.getStores()), Store::getId, "store", names);
        validateIds(safeList(data.getOrders()), Order::getId, "order", names);
        validateIds(safeList(data.getVehicles()), Vehicle::getId, "vehicle", names);
        validateIds(safeList(data.getTimeWindows()), TimeWindow::getId, "time-window", names);
    }

    private <T> void validateIds(
            List<T> items,
            java.util.function.Function<T, String> idGetter,
            String prefix,
            Set<String> names
    ) {
        for (T item : items) {
            if (item == null) {
                throw new IllegalArgumentException("Обнаружен пустой объект типа " + prefix);
            }
            String id = idGetter.apply(item);
            String localName = buildLocalName(prefix, id);
            if (!names.add(localName)) {
                throw new IllegalArgumentException("Обнаружен повторяющийся ID агента: " + localName);
            }
        }
    }

    private <T> List<T> safeList(List<T> items) {
        return items == null ? Collections.emptyList() : items;
    }
}