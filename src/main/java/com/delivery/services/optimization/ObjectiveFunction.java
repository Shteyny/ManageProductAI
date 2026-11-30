package com.delivery.services.optimization;

/** Целевая функция F = alpha*W + beta*L + gamma*G + delta*T + epsilon*R. */
public class ObjectiveFunction {
    public double calculate(double w, double l, double g, double t, double r,
                            double alpha, double beta, double gamma,
                            double delta, double epsilon) {
        return alpha*w + beta*l + gamma*g + delta*t + epsilon*r;
    }
}
