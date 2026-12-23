package com.delivery.agents.store;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.services.optimization.RouteAuction.Manifest;
import com.delivery.communication.MessageTypes;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.model.Store;
import com.delivery.dto.StoreConstraintCheckRequest;
import com.delivery.dto.StoreConstraintCheckResponse;
import jade.lang.acl.ACLMessage;

/**
 * Агент магазина.
 *
 * Представляет магазин, хранит его параметры и проверяет ограничения приёмки.
 */
public class StoreAgent extends AbstractDeliveryAgent {

    private Store store;

    @Override
    protected Runnable prepare(Manifest manifest) {
        for (var stop : manifest.stops()) {
            if (!store.getId().equals(stop.getStoreId()) || stop.getQuantity() <= 0) return null;
        }
        return () -> { };
    }

    @Override
    protected void onStart() throws Exception {
        store = getRequiredArgument(Store.class);

        registerInDirectory(AgentType.STORE);

        System.out.println(
                "[Store] Initialized: "
                        + store.getName()
                        + " | ID: " + store.getId()
        );

        notifyDispatcherReady(AgentType.STORE);
    }

    @Override
    protected void handleAclMessage(ACLMessage message) {
        if (MessageTypes.CHECK_STORE_CONSTRAINTS.equals(message.getProtocol())) {
            StoreConstraintCheckRequest req = getMessageFactory()
                    .parsePayload(message, StoreConstraintCheckRequest.class);

            String orderId = req != null ? req.getOrderId() : "unknown";
            boolean storeMatches = req != null && store.getId() != null
                    && store.getId().equals(req.getStoreId());
            boolean validQty = req != null && req.getQuantity() > 0;

            if (!storeMatches || !validQty) {
                send(getMessageFactory().createReply(
                        message,
                        ACLMessage.REFUSE,
                        new StoreConstraintCheckResponse(
                                orderId, store.getId(), false,
                                !storeMatches ? "Неверный storeId для магазина" : "Некорректный объём заказа"
                        )
                ));
                return;
            }

            send(getMessageFactory().createReply(
                    message,
                    ACLMessage.INFORM,
                    new StoreConstraintCheckResponse(
                            orderId, store.getId(), true, "Ограничения магазина соблюдены"
                    )
            ));
            return;
        }

        super.handleAclMessage(message);
    }

    public Store getStore() {
        return store;
    }
}