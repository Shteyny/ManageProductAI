
package com.delivery.agents.optimizer;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.domain.enums.AgentType;

/**
 * Агент оптимизации плана доставки.
 *
 * Оценивает сформированный план и предлагает улучшения.
 */
public class OptimizerAgent extends AbstractDeliveryAgent {

    @Override
    protected void onStart() throws Exception {
        registerInDirectory(AgentType.OPTIMIZER);

        System.out.println(
                "[Optimizer] OptimizerAgent initialized."
        );
    }
}
