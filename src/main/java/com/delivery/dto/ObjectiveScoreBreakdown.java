package com.delivery.dto;

/**
 * Разбивка значения целевой функции F = alpha*W + beta*L + gamma*G + delta*T + epsilon*R.
 */
public class ObjectiveScoreBreakdown {
    private double w;
    private double l;
    private double g;
    private double t;
    private double r;
    private double total;

    public ObjectiveScoreBreakdown() {
    }

    public ObjectiveScoreBreakdown(double w, double l, double g, double t, double r, double total) {
        this.w = w;
        this.l = l;
        this.g = g;
        this.t = t;
        this.r = r;
        this.total = total;
    }

    public double getW() { return w; }
    public void setW(double w) { this.w = w; }

    public double getL() { return l; }
    public void setL(double l) { this.l = l; }

    public double getG() { return g; }
    public void setG(double g) { this.g = g; }

    public double getT() { return t; }
    public void setT(double t) { this.t = t; }

    public double getR() { return r; }
    public void setR(double r) { this.r = r; }

    public double getTotal() { return total; }
    public void setTotal(double total) { this.total = total; }

    @Override
    public String toString() {
        return String.format(
                "F=%.4f [W=%.4f, L=%.4f, G=%.4f, T=%.4f, R=%.4f]",
                total, w, l, g, t, r
        );
    }
}