package com.delivery.config;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Конфигурация подключения к платформе JADE и роли узла (сервер / клиент).
 */
public class SystemConfig {

    private static final String PROPERTIES_FILE = "application.properties";

    private final String platformHost;
    private final int platformPort;
    private final boolean mainContainer;
    private final String role;
    private final String clientAgentType;
    private final String clientAgentId;

    public SystemConfig(String platformHost, int platformPort, boolean mainContainer) {
        this(
                platformHost,
                platformPort,
                mainContainer,
                mainContainer ? "server" : "client",
                null,
                null
        );
    }

    public SystemConfig(
            String platformHost,
            int platformPort,
            boolean mainContainer,
            String role,
            String clientAgentType,
            String clientAgentId
    ) {
        this.platformHost = platformHost != null && !platformHost.isBlank()
                ? platformHost.trim()
                : "localhost";
        this.platformPort = platformPort > 0 ? platformPort : 1099;
        this.mainContainer = mainContainer;
        this.role = role != null && !role.isBlank()
                ? role.trim().toLowerCase()
                : (mainContainer ? "server" : "client");
        this.clientAgentType = clientAgentType;
        this.clientAgentId = clientAgentId;
    }

    public static SystemConfig defaultConfig() {
        return fromArgs(new String[0]);
    }

    public static SystemConfig fromArgs(String[] args) {
        Properties props = loadProperties();

        String host = firstNonBlank(
                System.getProperty("jade.host"),
                props.getProperty("jade.host"),
                "localhost"
        );

        int port = parseIntOrDefault(
                firstNonBlank(System.getProperty("jade.port"), props.getProperty("jade.port")),
                1099
        );

        boolean main = parseBooleanOrDefault(
                firstNonBlank(System.getProperty("jade.main-container"), props.getProperty("jade.main-container")),
                true
        );

        String role = main ? "server" : "client";
        String clientAgentType = null;
        String clientAgentId = null;

        if (args != null) {
            for (String arg : args) {
                if (arg == null) {
                    continue;
                }
                if (arg.startsWith("--role=")) {
                    role = arg.substring("--role=".length()).trim().toLowerCase();
                    if ("client".equals(role) && !arg.contains("main")) {
                        main = false;
                    } else if ("server".equals(role)) {
                        main = true;
                    }
                } else if (arg.startsWith("--host=")) {
                    host = arg.substring("--host=".length()).trim();
                } else if (arg.startsWith("--port=")) {
                    port = parseIntOrDefault(arg.substring("--port=".length()).trim(), port);
                } else if (arg.startsWith("--main=")) {
                    main = parseBooleanOrDefault(arg.substring("--main=".length()).trim(), main);
                } else if (arg.startsWith("--agent-type=")) {
                    clientAgentType = arg.substring("--agent-type=".length()).trim();
                } else if (arg.startsWith("--agent-id=")) {
                    clientAgentId = arg.substring("--agent-id=".length()).trim();
                }
            }
        }

        return new SystemConfig(host, port, main, role, clientAgentType, clientAgentId);
    }

    private static Properties loadProperties() {
        Properties properties = new Properties();
        try (InputStream in = SystemConfig.class.getClassLoader().getResourceAsStream(PROPERTIES_FILE)) {
            if (in != null) {
                properties.load(in);
            }
        } catch (IOException ignored) {
            // Используем значения по умолчанию при отсутствии файла настроек
        }
        return properties;
    }

    private static String firstNonBlank(String... candidates) {
        if (candidates == null) {
            return null;
        }
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate.trim();
            }
        }
        return null;
    }

    private static int parseIntOrDefault(String value, int defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return defaultValue;
        }
    }

    private static boolean parseBooleanOrDefault(String value, boolean defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        return Boolean.parseBoolean(value.trim());
    }

    public String getPlatformHost() {
        return platformHost;
    }

    public int getPlatformPort() {
        return platformPort;
    }

    public boolean isMainContainer() {
        return mainContainer;
    }

    public String getRole() {
        return role;
    }

    public String getClientAgentType() {
        return clientAgentType;
    }

    public String getClientAgentId() {
        return clientAgentId;
    }
}