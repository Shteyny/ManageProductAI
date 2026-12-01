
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
public class JadeContainerManager implements AutoCloseable {

    private final SystemConfig config;
    private AgentContainer container;
    private boolean initializedRuntime;

    public JadeContainerManager(SystemConfig config) {
        this.config = config;
    }

    /**
     * Создаёт главный контейнер JADE.
     */
    private void initializeContainer() {
        Runtime runtime = Runtime.instance();
        runtime.setCloseVM(false);
        initializedRuntime = true;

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

        if (container == null) throw new IllegalStateException("Не удалось создать основной JADE-контейнер.");
        System.out.println("[JADE] Main container created.");
    }

    /**
     * Создаёт и запускает агента.
     */
    public void startAgent(String localName, Class<?> agentClass, Object... arguments) {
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
                    arguments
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

    @Override public synchronized void close() {
        if (!initializedRuntime) return;
        var stopped = new java.util.concurrent.CompletableFuture<Void>();
        Runtime.instance().invokeOnTermination(() -> stopped.complete(null));
        try {
            if (container != null && container.isJoined()) {
                var shutdown = container.createNewAgent("shutdown-" + java.util.UUID.randomUUID(),
                        PlatformShutdownAgent.class.getName(), new Object[0]);
                shutdown.start();
                stopped.get(15, java.util.concurrent.TimeUnit.SECONDS);
            } else Runtime.instance().shutDown();
        } catch (Exception exception) { throw new IllegalStateException("Не удалось завершить JADE-платформу.", exception); }
        finally { container = null; initializedRuntime = false; }
    }

    public AgentContainer getContainer() {
        return container;
    }
}
