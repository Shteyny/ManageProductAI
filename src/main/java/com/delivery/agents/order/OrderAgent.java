
package com.delivery.agents.order;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.model.Order;

/**
 * Агент отдельного заказа.
 *
 * Представляет заказ и участвует в планировании доставки.
 */
public class OrderAgent extends AbstractDeliveryAgent {

    private Order order;

    @Override
    protected void onStart() throws Exception {
        order = getRequiredArgument(Order.class);

        registerInDirectory(AgentType.ORDER);

        System.out.println(
                "[Order] Initialized: "
                        + order.getId()
                        + " | Store: " + order.getStoreId()
                        + " | Quantity: " + order.getQuantity()
        );
    }

    public Order getOrder() {
        return order;
    }
}
