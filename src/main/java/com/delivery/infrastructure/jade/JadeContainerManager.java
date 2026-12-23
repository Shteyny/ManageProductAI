package com.delivery.infrastructure.jade;

import com.delivery.config.SystemConfig;
import jade.core.Profile;
import jade.core.ProfileImpl;
import jade.core.Runtime;
import jade.core.Specifier;
import jade.wrapper.AgentContainer;
import jade.wrapper.AgentController;
import jade.wrapper.StaleProxyException;

/**
 * Управляет созданием основного (Main Container) и клиентского (Agent Container)
 * контейнеров JADE и запуском агентов в сетевом режиме.
 */
public class JadeContainerManager {

    private final SystemConfig config;
    private AgentContainer container;

    public JadeContainerManager(SystemConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("SystemConfig не должен быть null.");
        }
        this.config = config;
    }

    /**
     * Создаёт главный контейнер (сервер) или подключается как клиентский контейнер.
     */
    public synchronized void initializeContainer() {
        if (container != null) {
            return;
        }

        Runtime runtime = Runtime.instance();

        Profile profile = new ProfileImpl(
                config.getPlatformHost(),
                config.getPlatformPort(),
                config.isMainContainer() ? System.getProperty("jade.platform.id") : null
        );
        // JADE publishes this address for callbacks from the other containers.
        profile.setParameter(Profile.LOCAL_HOST, localAddress());
        profile.setParameter(Profile.MAIN, Boolean.toString(config.isMainContainer()));
        profile.setParameter(Profile.GUI, Boolean.toString(
                config.isMainContainer() && Boolean.getBoolean("jade.rma")));

        String mtpUrl = System.getProperty("jade.mtp.url");
        if (config.isMainContainer() && mtpUrl != null) {
            var http = new Specifier();
            http.setClassName("jade.mtp.http.MessageTransportProtocol");
            http.setArgs(new Object[]{mtpUrl});
            var transports = new jade.util.leap.ArrayList();
            transports.add(http);
            profile.setSpecifiers(Profile.MTPS, transports);
        }

        String localPort = System.getProperty("jade.local.port");
        if (!config.isMainContainer() && localPort != null) {
            profile.setParameter(Profile.LOCAL_PORT, localPort);
        }

        if (config.isMainContainer()) {
            container = runtime.createMainContainer(profile);
            requireContainer();
            System.out.println(
                    "[JADE] Main container created at "
                            + config.getPlatformHost() + ":" + config.getPlatformPort()
            );
        } else {
            container = runtime.createAgentContainer(profile);
            requireContainer();
            System.out.println(
                    "[JADE] Client agent container connected to "
                            + config.getPlatformHost() + ":" + config.getPlatformPort()
            );
        }
    }

    private String localAddress() {
        if (config.isMainContainer()) return config.getPlatformHost();
        String override = System.getProperty("jade.local.host");
        if (override != null && !override.isBlank()) return override;
        // Ask the OS which local interface routes to the server without sending a packet.
        try (var socket = new java.net.DatagramSocket()) {
            socket.connect(java.net.InetAddress.getByName(config.getPlatformHost()), config.getPlatformPort());
            return socket.getLocalAddress().getHostAddress();
        } catch (java.io.IOException error) {
            throw new IllegalStateException("Не удалось определить адрес клиента JADE", error);
        }
    }

    private void requireContainer() {
        if (container == null) {
            throw new IllegalStateException("Не удалось запустить контейнер JADE для "
                    + config.getPlatformHost() + ":" + config.getPlatformPort());
        }
    }

    public void startAgent(String localName, Class<?> agentClass) {
        startAgent(localName, agentClass, new Object[0]);
    }

    public void startAgent(String localName, Class<?> agentClass, Object[] arguments) {
        try {
            if (container == null) {
                initializeContainer();
            }

            System.out.println("[JADE] Creating agent: " + localName);

            AgentController controller = container.createNewAgent(
                    localName,
                    agentClass.getName(),
                    arguments != null ? arguments : new Object[0]
            );

            controller.start();

            System.out.println("[JADE] Start command sent to agent: " + localName);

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

    public SystemConfig getConfig() {
        return config;
    }
}
