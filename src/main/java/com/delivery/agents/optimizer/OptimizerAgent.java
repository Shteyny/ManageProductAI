
package com.delivery.agents.optimizer;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.domain.enums.AgentType;
import com.delivery.communication.MessageTypes;
import com.delivery.dto.optimization.OptimizationRequest;
import com.delivery.services.optimization.OptimizationService;
import jade.lang.acl.ACLMessage;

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
    @Override
    protected boolean handleRequest(ACLMessage request) {
        if (!MessageTypes.OPTIMIZE_PLAN.equals(request.getOntology())) return false;
        OptimizationRequest task = messages.readContent(request, OptimizationRequest.class);
        inform(request, MessageTypes.OPTIMIZATION_RESULT, new OptimizationService().optimize(task));
        return true;
    }
}
