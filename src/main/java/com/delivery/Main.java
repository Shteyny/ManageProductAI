package com.delivery;

import com.delivery.agents.dispatcher.DispatcherAgent;
import com.delivery.config.SystemConfig;
import com.delivery.infrastructure.jade.JadeContainerManager;

/** Точка входа приложения. */
public final class Main {
    private Main() {}
    public static void main(String[] args) {
        SystemConfig config = SystemConfig.defaultConfig();
        new JadeContainerManager(config).startAgent("dispatcher", DispatcherAgent.class);
    }
}
