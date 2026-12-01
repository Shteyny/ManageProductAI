
package com.delivery.agents.store;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.domain.enums.AgentType;
import com.delivery.communication.MessageTypes;
import com.delivery.communication.RequestRefusedException;
import com.delivery.domain.model.DeliveryAssignment;
import com.delivery.dto.scheduling.*;
import jade.lang.acl.ACLMessage;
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

    @Override
    protected boolean handleRequest(ACLMessage request) {
        switch (request.getOntology()) {
            case MessageTypes.FIND_STORE -> inform(request, request.getOntology(), store);
            case MessageTypes.VALIDATE_PLACEMENT -> {
                DeliveryAssignment assignment = messages.readContent(request, DeliveryAssignment.class);
                if (!store.getId().equals(assignment.storeId())) {
                    throw new RequestRefusedException("Заказ предназначен другому магазину.");
                }
                inform(request, request.getOntology(), new ReservationKey(assignment.reservationId()));
            }
            default -> { return false; }
        }
        return true;
    }

    public Store getStore() {
        return store;
    }
}
