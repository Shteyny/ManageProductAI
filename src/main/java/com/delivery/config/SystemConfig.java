package com.delivery.config;

/** Базовая конфигурация JADE. */
public class SystemConfig {
    private final String platformHost;
    private final int platformPort;
    private final boolean mainContainer;

    public SystemConfig(String platformHost, int platformPort, boolean mainContainer) {
        this.platformHost = platformHost;
        this.platformPort = platformPort;
        this.mainContainer = mainContainer;
    }
    public static SystemConfig defaultConfig() {
        return new SystemConfig("localhost", 1099, true);
    }
    public String getPlatformHost() { return platformHost; }
    public int getPlatformPort() { return platformPort; }
    public boolean isMainContainer() { return mainContainer; }
}
