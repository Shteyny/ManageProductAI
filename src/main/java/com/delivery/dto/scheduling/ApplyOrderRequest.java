package com.delivery.dto.scheduling;

public record ApplyOrderRequest(OrderPlanningResult result, PlanningOptions options) {
    public ApplyOrderRequest {
        java.util.Objects.requireNonNull(result);
        java.util.Objects.requireNonNull(options);
    }
}
