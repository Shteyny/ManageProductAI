package com.delivery.dto;

import com.delivery.domain.model.DeliveryPlan;

/**
 * Запрос агенту оптимизации на улучшение допустимого плана доставки.
 */
public class OptimizationRequest {
    private DeliveryPlan plan;
    private InitializationData data;

    public OptimizationRequest() {
    }

    public OptimizationRequest(DeliveryPlan plan, InitializationData data) {
        this.plan = plan;
        this.data = data;
    }

    public DeliveryPlan getPlan() {
        return plan;
    }

    public void setPlan(DeliveryPlan plan) {
        this.plan = plan;
    }

    public InitializationData getData() {
        return data;
    }

    public void setData(InitializationData data) {
        this.data = data;
    }
}