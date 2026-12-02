package com.delivery.dto;

import com.delivery.domain.model.DeliveryPlan;

/**
 * Результат работы оптимизатора с исходной и итоговой оценками плана.
 */
public class OptimizationResult {
    private DeliveryPlan optimizedPlan;
    private ObjectiveScoreBreakdown initialScore;
    private ObjectiveScoreBreakdown finalScore;
    private int iterationsPerformed;
    private int acceptedImprovements;
    private String summary;

    public OptimizationResult() {
    }

    public DeliveryPlan getOptimizedPlan() { return optimizedPlan; }
    public void setOptimizedPlan(DeliveryPlan optimizedPlan) { this.optimizedPlan = optimizedPlan; }

    public ObjectiveScoreBreakdown getInitialScore() { return initialScore; }
    public void setInitialScore(ObjectiveScoreBreakdown initialScore) { this.initialScore = initialScore; }

    public ObjectiveScoreBreakdown getFinalScore() { return finalScore; }
    public void setFinalScore(ObjectiveScoreBreakdown finalScore) { this.finalScore = finalScore; }

    public int getIterationsPerformed() { return iterationsPerformed; }
    public void setIterationsPerformed(int iterationsPerformed) { this.iterationsPerformed = iterationsPerformed; }

    public int getAcceptedImprovements() { return acceptedImprovements; }
    public void setAcceptedImprovements(int acceptedImprovements) { this.acceptedImprovements = acceptedImprovements; }

    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
}