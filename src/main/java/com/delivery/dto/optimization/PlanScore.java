package com.delivery.dto.optimization;

/** Сначала минимизируется неназначенное количество/приоритет, затем взвешенная оценка. */
public record PlanScore(int unplacedOrders, long unplacedPriority, double w, double l,
                         double g, double t, double r, double objective) implements Comparable<PlanScore> {
    @Override public int compareTo(PlanScore other) {
        int coverage = Integer.compare(unplacedOrders, other.unplacedOrders);
        if (coverage != 0) return coverage;
        int priority = Long.compare(unplacedPriority, other.unplacedPriority);
        if (priority != 0) return priority;
        double difference = objective - other.objective;
        return Math.abs(difference) <= 1e-9 ? 0 : difference < 0 ? -1 : 1;
    }
}
