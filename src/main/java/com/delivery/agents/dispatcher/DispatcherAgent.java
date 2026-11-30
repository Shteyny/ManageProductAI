
package com.delivery.agents.dispatcher;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.domain.enums.AgentType;
import com.delivery.dto.AgentRegistrationData;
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

        InitializationService initializationService =
                new InitializationService(getContainerController());

        // 3. Загружаем данные и создаём остальных агентов.
        agentRegistry.addAll(
                initializationService.initialize()
        );

        System.out.println(
                "[Dispatcher] Agent registry updated: "
                        + agentRegistry.size()
                        + " agents."
        );

        System.out.println(
                "[Dispatcher] System initialization completed."
        );
    }

    public List<AgentRegistrationData> getAgentRegistry() {
        return new ArrayList<>(agentRegistry);
    }
}
