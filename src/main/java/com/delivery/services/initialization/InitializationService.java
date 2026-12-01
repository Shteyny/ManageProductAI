package com.delivery.services.initialization;

import com.delivery.dto.AgentRegistrationData;
import com.delivery.dto.InitializationData;
import com.delivery.infrastructure.jade.AgentFactory;
import com.delivery.io.InputDataLoader;
import jade.wrapper.ContainerController;
import java.nio.file.Path;
import java.util.List;

/** Сначала импорт и полная проверка, затем создание агентов. */
public class InitializationService {
    private final ContainerController container;
    private final AgentFactory agentFactory = new AgentFactory();
    private InitializationData initializationData;

    public InitializationService(ContainerController container) {
        if (container == null) throw new IllegalArgumentException("JADE ContainerController не должен быть null.");
        this.container = container;
    }

    public List<AgentRegistrationData> initialize() throws Exception {
        return initialize(Path.of(System.getProperty("delivery.input", "data/input/delivery-data.json")));
    }

    public List<AgentRegistrationData> initialize(Path path) throws Exception {
        initializationData = null;
        InitializationData data = new InputDataLoader().load(path);
        System.out.println("[Initialization] Входные данные проверены: " + path.toAbsolutePath());
        List<AgentRegistrationData> registrations = agentFactory.createAgents(container, data);
        initializationData = data;
        System.out.println("[Initialization] Запущено агентов: " + registrations.size());
        return registrations;
    }
    public InitializationData getInitializationData() { return initializationData; }
}
