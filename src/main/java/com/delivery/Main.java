package com.delivery;

import com.delivery.agents.dispatcher.DispatcherAgent;
import com.delivery.agents.order.OrderAgent;
import com.delivery.agents.vehicle.VehicleAgent;
import com.delivery.config.SystemConfig;
import com.delivery.domain.model.Order;
import com.delivery.domain.model.Vehicle;
import com.delivery.infrastructure.jade.JadeContainerManager;

/**
 * Точка входа приложения с поддержкой сетевого запуска (сервер и удалённые клиенты).
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        var options = java.util.Arrays.asList(args);
        if (options.contains("--rental-platform")) {
            SystemConfig config = SystemConfig.fromArgs(args);
            if (!config.isMainContainer()) {
                throw new IllegalArgumentException("--rental-platform требует главный контейнер");
            }
            if (options.contains("--gui")) {
                com.delivery.gui.RentalGuiFrame.launch(config);
            } else {
                new JadeContainerManager(config).startAgent("rental-dispatcher",
                        com.delivery.rental.agents.RentalDispatcherAgent.class);
            }
            return;
        }
        if (options.contains("--gui")) {
            com.delivery.gui.GuiLauncher.main(args);
            return;
        }
        SystemConfig config = SystemConfig.fromArgs(args);
        JadeContainerManager containerManager = new JadeContainerManager(config);
        containerManager.initializeContainer();

        if (config.isMainContainer() || "server".equalsIgnoreCase(config.getRole())) {
            if (!options.contains("--remote-rental")) {
                containerManager.startAgent("rental-dispatcher", com.delivery.rental.agents.RentalDispatcherAgent.class);
            }
            containerManager.startAgent("dispatcher", DispatcherAgent.class);
            return;
        }

        // Режим удалённого клиента на 2-й машине: подключаемся к Main Container сервера
        // и запускаем удалённого агента (по умолчанию дополнительный автомобиль V-REMOTE).
        String agentType = config.getClientAgentType() != null
                ? config.getClientAgentType().toLowerCase()
                : "vehicle";
        String agentId = config.getClientAgentId() != null
                ? config.getClientAgentId()
                : "V-REMOTE";

        if ("rental".equals(agentType)) {
            containerManager.startAgent("rental-dispatcher", com.delivery.rental.agents.RentalDispatcherAgent.class);
        } else if ("order".equals(agentType)) {
            Order remoteOrder = new Order();
            remoteOrder.setId(agentId);
            remoteOrder.setProductId("P-REMOTE");
            remoteOrder.setQuantity(10);
            remoteOrder.setStoreId("S001");
            remoteOrder.setPriority(2);
            containerManager.startAgent("order-" + agentId, OrderAgent.class, new Object[]{remoteOrder});
        } else {
            Vehicle remoteVehicle = new Vehicle();
            remoteVehicle.setId(agentId);
            remoteVehicle.setCapacity(80.0);
            remoteVehicle.setCostPerKm(22.0);
            remoteVehicle.setAvailable(true);
            containerManager.startAgent("vehicle-" + agentId, VehicleAgent.class, new Object[]{remoteVehicle});
        }
    }
}
