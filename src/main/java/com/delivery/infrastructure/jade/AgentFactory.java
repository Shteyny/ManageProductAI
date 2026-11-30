
package com.delivery.infrastructure.jade;

import com.delivery.agents.optimizer.OptimizerAgent;
import com.delivery.agents.order.OrderAgent;
import com.delivery.agents.store.StoreAgent;
import com.delivery.agents.timewindow.TimeWindowAgent;
import com.delivery.agents.vehicle.VehicleAgent;
import com.delivery.domain.model.Order;
import com.delivery.domain.model.Store;
import com.delivery.domain.model.TimeWindow;
import com.delivery.domain.model.Vehicle;
import com.delivery.dto.AgentRegistrationData;
import com.delivery.dto.InitializationData;
import jade.wrapper.ContainerController;
import jade.wrapper.AgentController;
import jade.wrapper.StaleProxyException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Фабрика создания агентов системы доставки.
 *
 * Создаёт агентов на основании проверенных исходных данных.
 */
public class AgentFactory {

    /**
     * Создаёт все агенты на основании входных данных.
     *
     * @param container JADE-контейнер
     * @param data проверенные исходные данные
     * @return сведения о созданных агентах
     */
    public List<AgentRegistrationData> createAgents(
            ContainerController container,
            InitializationData data
    ) throws StaleProxyException {

        if (container == null) {
            throw new IllegalArgumentException(
                    "JADE container не должен быть null."
            );
        }

        if (data == null) {
            throw new IllegalArgumentException(
                    "InitializationData не должен быть null."
            );
        }

        validateData(data);

        List<AgentRegistrationData> registrations =
                new ArrayList<>();

        for (Store store : safeList(data.getStores())) {
            registrations.add(
                    createAgent(
                            container,
                            "store",
                            store.getId(),
                            StoreAgent.class,
                            store,
                            "STORE",
                            "delivery-store"
                    )
            );
        }

        for (Order order : safeList(data.getOrders())) {
            registrations.add(
                    createAgent(
                            container,
                            "order",
                            order.getId(),
                            OrderAgent.class,
                            order,
                            "ORDER",
                            "delivery-order"
                    )
            );
        }

        for (Vehicle vehicle : safeList(data.getVehicles())) {
            registrations.add(
                    createAgent(
                            container,
                            "vehicle",
                            vehicle.getId(),
                            VehicleAgent.class,
                            vehicle,
                            "VEHICLE",
                            "delivery-vehicle"
                    )
            );
        }

        for (TimeWindow timeWindow : safeList(data.getTimeWindows())) {
            registrations.add(
                    createAgent(
                            container,
                            "time-window",
                            timeWindow.getId(),
                            TimeWindowAgent.class,
                            timeWindow,
                            "TIME_WINDOW",
                            "delivery-time-window"
                    )
            );
        }

        registrations.add(
                createAgent(
                        container,
                        "optimizer",
                        "main",
                        OptimizerAgent.class,
                        null,
                        "OPTIMIZER",
                        "delivery-optimizer"
                )
        );

        return registrations;
    }

    /**
     * Создаёт и запускает одного агента.
     */
    private <T> AgentRegistrationData createAgent(
            ContainerController container,
            String prefix,
            String id,
            Class<?> agentClass,
            T argument,
            String agentType,
            String serviceName
    ) throws StaleProxyException {

        String localName = buildLocalName(prefix, id);

        Object[] arguments = argument == null
                ? new Object[0]
                : new Object[]{argument};

        AgentController controller = container.createNewAgent(
                localName,
                agentClass.getName(),
                arguments
        );

        controller.start();

        System.out.println(
                "[AgentFactory] Started: " + localName
        );

        return new AgentRegistrationData(
                localName,
                agentType,
                serviceName
        );
    }

    /**
     * Формирует допустимое имя JADE-агента.
     */
    private String buildLocalName(String prefix, String id) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "ID агента не должен быть пустым."
            );
        }

        String safeId = id.trim().replaceAll(
                "[^a-zA-Z0-9_.-]",
                "_"
        );

        return prefix + "-" + safeId;
    }

    /**
     * Проверяет исходные данные до запуска агентов.
     */
    private void validateData(InitializationData data) {
        Set<String> names = new HashSet<>();

        validateIds(
                safeList(data.getStores()),
                Store::getId,
                "store",
                names
        );

        validateIds(
                safeList(data.getOrders()),
                Order::getId,
                "order",
                names
        );

        validateIds(
                safeList(data.getVehicles()),
                Vehicle::getId,
                "vehicle",
                names
        );

        validateIds(
                safeList(data.getTimeWindows()),
                TimeWindow::getId,
                "time-window",
                names
        );
    }

    private <T> void validateIds(
            List<T> items,
            java.util.function.Function<T, String> idGetter,
            String prefix,
            Set<String> names
    ) {
        for (T item : items) {
            if (item == null) {
                throw new IllegalArgumentException(
                        "Обнаружен пустой объект типа " + prefix
                );
            }

            String id = idGetter.apply(item);

            String localName = buildLocalName(prefix, id);

            if (!names.add(localName)) {
                throw new IllegalArgumentException(
                        "Обнаружен повторяющийся ID агента: " + localName
                );
            }
        }
    }

    private <T> List<T> safeList(List<T> items) {
        return items == null
                ? Collections.emptyList()
                : items;
    }
}
