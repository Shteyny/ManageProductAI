package com.delivery.dto.optimization;

import com.delivery.domain.model.DeliveryPlan;

public record OptimizationResult(DeliveryPlan plan, OptimizationReport report) {}
