package com.delivery.services.optimization;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ObjectiveFunctionTest {
    @Test
    void calculatesWeightedSum() {
        ObjectiveFunction function = new ObjectiveFunction();
        double result = function.calculate(1, 2, 3, 4, 5, 1, 1, 1, 1, 1);
        assertEquals(15.0, result, 0.0001);
    }
}
