package com.delivery.dto.scheduling;

/** Длительность разгрузки и средняя скорость приближённого перемещения между магазинами. */
public record PlanningOptions(int serviceMinutes, Double averageSpeedKmh) {
    public PlanningOptions(int serviceMinutes) { this(serviceMinutes, 40.0); }
    public PlanningOptions {
        if (averageSpeedKmh == null) averageSpeedKmh = 40.0; // Совместимость сохранённых снимков схемы 1.
        if (serviceMinutes <= 0 || serviceMinutes > 1440 || !Double.isFinite(averageSpeedKmh) || averageSpeedKmh <= 0) {
            throw new IllegalArgumentException("Разгрузка должна занимать 1–1440 минут, средняя скорость должна быть положительной и конечной.");
        }
    }
    public static PlanningOptions defaults() {
        return new PlanningOptions(Integer.getInteger("delivery.serviceMinutes", 30),
                Double.parseDouble(System.getProperty("delivery.averageSpeedKmh", "40")));
    }
}
