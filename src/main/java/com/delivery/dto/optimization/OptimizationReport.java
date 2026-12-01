package com.delivery.dto.optimization;

public record OptimizationReport(PlanScore initialScore, PlanScore finalScore, int candidatesEvaluated,
                                  int acceptedMoves, String stopReason, boolean applied) {}
