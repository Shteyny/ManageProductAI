package com.delivery;

import com.delivery.agents.dispatcher.DispatcherAgent;
import com.delivery.config.RunCompletion;
import com.delivery.config.SystemConfig;
import com.delivery.infrastructure.jade.JadeContainerManager;
import java.util.concurrent.TimeUnit;

/** Обычный режим остаётся активным; delivery.batch=true завершает один прогон после экспорта. */
public final class Main {
    private Main() {}
    public static void main(String[] args) throws Exception {
        JadeContainerManager manager = new JadeContainerManager(SystemConfig.defaultConfig());
        if (Boolean.getBoolean("delivery.batch")) {
            try (manager) {
                RunCompletion completion = new RunCompletion();
                manager.startAgent("dispatcher", DispatcherAgent.class, completion);
                var plan = completion.future().get(Long.getLong("delivery.runTimeoutSeconds", 300L), TimeUnit.SECONDS);
                if ("REQUIRES_REPLANNING".equals(plan.getStatus())) throw new IllegalStateException("План требует переразмещения.");
                System.out.println("[Main] Пакетный запуск завершён.");
            }
        } else {
            Runtime.getRuntime().addShutdownHook(new Thread(manager::close, "delivery-shutdown"));
            manager.startAgent("dispatcher", DispatcherAgent.class);
        }
    }
}
