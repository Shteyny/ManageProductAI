
package com.delivery.infrastructure.jade;

import com.delivery.config.SystemConfig;
import jade.core.Profile;
import jade.core.ProfileImpl;
import jade.core.Runtime;
import jade.wrapper.AgentContainer;
import jade.wrapper.AgentController;
import jade.wrapper.StaleProxyException;

/**
 * Управляет созданием основного JADE-контейнера
 * и запуском агентов.
 */
public class JadeContainerManager {

    private final SystemConfig config;
    private AgentContainer container;

    public JadeContainerManager(SystemConfig config) {
        this.config = config;
    }

    /**
     * Создаёт главный контейнер JADE.
     */
    private void initializeContainer() {
        Runtime runtime = Runtime.instance();

        Profile profile = new ProfileImpl(
                config.getPlatformHost(),
                config.getPlatformPort(),
                null
        );

        profile.setParameter(
                Profile.MAIN,
                Boolean.toString(config.isMainContainer())
        );

        profile.setParameter(Profile.GUI, "false");

        container = runtime.createMainContainer(profile);

        System.out.println("[JADE] Main container created.");
    }

    /**
     * Создаёт и запускает агента.
     */
    public void startAgent(String localName, Class<?> agentClass) {
        try {
            if (container == null) {
                initializeContainer();
            }

            System.out.println(
                    "[JADE] Creating agent: " + localName
            );

            AgentController controller = container.createNewAgent(
                    localName,
                    agentClass.getName(),
                    new Object[0]
            );

            controller.start();

            System.out.println(
                    "[JADE] Start command sent to agent: " + localName
            );

        } catch (StaleProxyException exception) {
            throw new IllegalStateException(
                    "Не удалось запустить агента: " + localName,
                    exception
            );
        }
    }

    public AgentContainer getContainer() {
        return container;
    }
}
