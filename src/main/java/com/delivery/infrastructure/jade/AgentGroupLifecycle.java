package com.delivery.infrastructure.jade;

import com.delivery.dto.AgentRegistrationData;
import jade.wrapper.ContainerController;
import jade.wrapper.ControllerException;
import java.util.ArrayList;
import java.util.List;

/** Останавливает только явно принадлежащих диспетчеру агентов. */
public class AgentGroupLifecycle {
    public List<String> stop(ContainerController container, List<AgentRegistrationData> registry) {
        List<String> errors = new ArrayList<>();
        for (int i = registry.size() - 1; i >= 0; i--) {
            String name = registry.get(i).getLocalName();
            jade.wrapper.AgentController controller;
            try { controller = container.getAgent(name); }
            catch (ControllerException absent) { continue; }
            try { controller.kill(); }
            catch (jade.wrapper.StaleProxyException failure) { errors.add(name + ": " + failure.getMessage()); }
        }
        return List.copyOf(errors);
    }
}
