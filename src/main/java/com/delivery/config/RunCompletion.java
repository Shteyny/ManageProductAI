package com.delivery.config;

import com.delivery.domain.model.DeliveryPlan;
import java.util.concurrent.CompletableFuture;

/** Сигнал завершения одного локального пакетного запуска. */
public final class RunCompletion {
    private final CompletableFuture<DeliveryPlan> future = new CompletableFuture<>();
    public CompletableFuture<DeliveryPlan> future() { return future; }
}
