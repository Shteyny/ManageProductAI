
package com.delivery.agents.store;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.model.Store;

/**
 * Агент магазина.
 *
 * Представляет магазин и хранит его параметры.
 */
public class StoreAgent extends AbstractDeliveryAgent {

    private Store store;

    @Override
    protected void onStart() throws Exception {
        store = getRequiredArgument(Store.class);

        registerInDirectory(AgentType.STORE);

        System.out.println(
                "[Store] Initialized: "
                        + store.getName()
                        + " | ID: " + store.getId()
        );
    }

    public Store getStore() {
        return store;
    }
}
