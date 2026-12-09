package com.delivery.services.scheduling;

import com.delivery.dto.*;
import com.delivery.domain.model.DeliveryPlan;
import java.util.function.Consumer;

public record PlanningCommand(InitializationData data, DeliveryPlan baseline,
                              Consumer<Result> callback) {
    public record Result(InitializationData data, DeliveryPlan plan, OptimizationResult optimization, String error) {}
}
