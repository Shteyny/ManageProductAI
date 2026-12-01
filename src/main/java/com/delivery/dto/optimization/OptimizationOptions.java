package com.delivery.dto.optimization;

public record OptimizationOptions(int maxIterations, int maxCandidates, long timeLimitMillis,
                                   double loadWeight, double capacityWeight) {
    public OptimizationOptions {
        if (maxIterations < 1 || maxIterations > 100 || maxCandidates < 1 || maxCandidates > 10000
                || timeLimitMillis < 1 || timeLimitMillis > 5000
                || !Double.isFinite(loadWeight) || loadWeight < 0
                || !Double.isFinite(capacityWeight) || capacityWeight < 0
                || !Double.isFinite(loadWeight + capacityWeight)) {
            throw new IllegalArgumentException("Некорректные лимиты или веса оптимизации.");
        }
    }
    public static OptimizationOptions defaults() {
        return new OptimizationOptions(10, 500, 1000, 1.0, 0.1);
    }
}
