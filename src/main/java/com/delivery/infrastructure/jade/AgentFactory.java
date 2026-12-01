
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

        List<AgentController> created = new ArrayList<>();
        AgentBatchControl batch = new AgentBatchControl();
        try {
            for (Store store : safeList(data.getStores())) {
                registrations.add(
                        createAgent(
                                container,
                                "store",
                                store.getId(),
                                StoreAgent.class,
                                store,
                                "STORE",
                                "delivery-store", created, batch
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
                                "delivery-order", created, batch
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
                                "delivery-vehicle", created, batch, new com.delivery.dto.scheduling.TravelContext(safeList(data.getStores()))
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
                                "delivery-time-window", created, batch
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
                            "delivery-optimizer", created, batch
                    )
            );

            // Сначала резервируем имена всей группы, затем запускаем setup().
            // Ошибка createNewAgent не прерывает чужую регистрацию в DF посреди запроса.
            for (int i = 0; i < created.size(); i++) {
                created.get(i).start();
                System.out.println("[AgentFactory] Started: " + registrations.get(i).getLocalName());
            }
            return registrations;
        } catch (StaleProxyException | RuntimeException failure) {
            batch.cancel();
            for (int i = created.size() - 1; i >= 0; i--) {
                // JADE kill() требует запущенный внутренний поток. Отменённая
                // группа завершится в setup() до регистрации и бизнес-логики.
                try { created.get(i).start(); }
                catch (StaleProxyException cleanup) { failure.addSuppressed(cleanup); }
                try { created.get(i).kill(); }
                catch (StaleProxyException cleanup) { failure.addSuppressed(cleanup); }
            }
            throw failure;
        }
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
            String serviceName,
            List<AgentController> created,
            AgentBatchControl batch,
            Object... extraArguments
    ) throws StaleProxyException {

        String localName = buildLocalName(prefix, id);

        List<Object> arguments = new ArrayList<>();
        if (argument != null) arguments.add(argument);
        arguments.addAll(java.util.Arrays.asList(extraArguments));
        arguments.add(batch);

        AgentController controller = container.createNewAgent(
                localName,
                agentClass.getName(),
                arguments.toArray()
        );

        created.add(controller);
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
