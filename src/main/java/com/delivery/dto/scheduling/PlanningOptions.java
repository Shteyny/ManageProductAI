package com.delivery.dto.scheduling;

/** Длительность разгрузки; перемещения пока не моделируются. */
public record PlanningOptions(int serviceMinutes) {
    public PlanningOptions {
        if (serviceMinutes <= 0 || serviceMinutes > 1440) {
            throw new IllegalArgumentException("Длительность разгрузки должна быть от 1 до 1440 минут.");
        }
    }
    public static PlanningOptions defaults() {
        return new PlanningOptions(Integer.getInteger("delivery.serviceMinutes", 30));
    }
}
