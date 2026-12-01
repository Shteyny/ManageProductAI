package com.delivery.infrastructure.jade;

import java.io.Serializable;
import java.util.concurrent.atomic.AtomicBoolean;

/** Общая отмена локальной группы до выполнения setup(); не является доменным аргументом. */
public final class AgentBatchControl implements Serializable {
    private final AtomicBoolean cancelled = new AtomicBoolean();
    public void cancel() { cancelled.set(true); }
    public boolean isCancelled() { return cancelled.get(); }
}
