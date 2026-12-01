package com.delivery.dto.optimization;

import com.delivery.domain.model.DeliveryPlan;
import com.delivery.dto.InitializationData;
import com.delivery.dto.scheduling.PlanningOptions;

public record OptimizationRequest(DeliveryPlan plan, InitializationData data,
                                   PlanningOptions planningOptions, OptimizationOptions options) {
    public OptimizationRequest {
        java.util.Objects.requireNonNull(plan);
        java.util.Objects.requireNonNull(data);
        java.util.Objects.requireNonNull(planningOptions);
        java.util.Objects.requireNonNull(options);
    }
}
