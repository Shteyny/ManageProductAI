package com.delivery.dto.export;

import com.delivery.domain.model.DeliveryPlan;
import com.delivery.dto.InitializationData;
import com.delivery.dto.optimization.OptimizationOptions;
import com.delivery.dto.scheduling.PlanningOptions;

/** Снимок результата и параметров; не является журналом восстановления живых броней. */
public record ReportSnapshot(int schemaVersion, DeliveryPlan plan, InitializationData input,
                              PlanningOptions planningOptions, OptimizationOptions optimizationOptions,
                              String failureReason) {
    public ReportSnapshot {
        if ((schemaVersion != 1 && schemaVersion != 2) || plan == null) throw new IllegalArgumentException("Некорректный снимок отчёта.");
    }
}
