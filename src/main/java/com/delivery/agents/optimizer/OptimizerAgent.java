package com.delivery.agents.optimizer;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.communication.MessageTypes;
import com.delivery.domain.enums.AgentType;
import com.delivery.dto.OptimizationRequest;
import com.delivery.dto.OptimizationResult;
import com.delivery.services.optimization.OptimizationService;
import jade.lang.acl.ACLMessage;

/**
 * Агент оптимизации плана доставки.
 *
 * Оценивает сформированный план и предлагает улучшения.
 */
public class OptimizerAgent extends AbstractDeliveryAgent {

    private final OptimizationService optimizationService =
            new OptimizationService();

    @Override
    protected void onStart() throws Exception {
        registerInDirectory(AgentType.OPTIMIZER);

        System.out.println(
                "[Optimizer] OptimizerAgent initialized."
        );

        notifyDispatcherReady(AgentType.OPTIMIZER);
    }

    @Override
    protected void handleAclMessage(ACLMessage message) {
        if (message.getPerformative() == ACLMessage.REQUEST
                && MessageTypes.OPTIMIZE_PLAN.equals(message.getProtocol())) {

            OptimizationRequest request = getMessageFactory()
                    .parsePayload(message, OptimizationRequest.class);

            OptimizationResult result = optimizationService.optimizePlan(
                    request != null ? request.getPlan() : null,
                    request != null ? request.getData() : null
            );

            ACLMessage reply = getMessageFactory().createReply(
                    message,
                    ACLMessage.INFORM,
                    result
            );
            reply.setProtocol(MessageTypes.OPTIMIZE_PLAN);
            send(reply);
            return;
        }

        super.handleAclMessage(message);
    }
}