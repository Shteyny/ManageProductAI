package com.delivery.agents.timewindow;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.services.optimization.RouteAuction.Manifest;
import com.delivery.communication.MessageTypes;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.model.TimeWindow;
import com.delivery.dto.TimeWindowReservationRequest;
import com.delivery.dto.TimeWindowReservationResponse;
import jade.lang.acl.ACLMessage;

/**
 * Агент временного окна доставки.
 *
 * Управляет доступностью и резервированием отдельного временного интервала.
 */
public class TimeWindowAgent extends AbstractDeliveryAgent {

    private TimeWindow timeWindow;
    private String reservedOrderId;

    @Override
    protected Runnable prepare(Manifest manifest) {
        if (manifest.stops().isEmpty()) return () -> reservedOrderId = null;
        if (manifest.stops().size() != 1) return null;
        var stop = manifest.stops().get(0);
        if (!timeWindow.getId().equals(stop.getTimeWindowId())
                || !timeWindow.getStart().equals(stop.getWindowStart())
                || !timeWindow.getEnd().equals(stop.getWindowEnd())
                || timeWindow.getStoreId() != null && !timeWindow.getStoreId().equals(stop.getStoreId())) return null;
        return () -> reservedOrderId = stop.getOrderId();
    }

    @Override
    protected void onStart() throws Exception {
        timeWindow = getRequiredArgument(TimeWindow.class);

        registerInDirectory(AgentType.TIME_WINDOW);

        System.out.println(
                "[TimeWindow] Initialized: "
                        + timeWindow.getId()
                        + " | Store: " + timeWindow.getStoreId()
                        + " | Interval: "
                        + timeWindow.getStart()
                        + " - "
                        + timeWindow.getEnd()
        );

        notifyDispatcherReady(AgentType.TIME_WINDOW);
    }

    @Override
    protected void handleAclMessage(ACLMessage message) {
        String protocol = message.getProtocol();

        if (MessageTypes.RESERVE_TIME_WINDOW.equals(protocol)) {
            TimeWindowReservationRequest req = getMessageFactory()
                    .parsePayload(message, TimeWindowReservationRequest.class);
            handleReserve(message, req);
            return;
        }

        if (MessageTypes.RELEASE_TIME_WINDOW.equals(protocol)) {
            TimeWindowReservationRequest req = getMessageFactory()
                    .parsePayload(message, TimeWindowReservationRequest.class);
            handleRelease(message, req);
            return;
        }

        super.handleAclMessage(message);
    }

    private void handleReserve(ACLMessage message, TimeWindowReservationRequest req) {
        String orderId = req != null ? req.getOrderId() : "unknown";
        String requestedStoreId = req != null ? req.getStoreId() : null;

        if (requestedStoreId != null && timeWindow.getStoreId() != null
                && !timeWindow.getStoreId().equals(requestedStoreId)) {
            send(getMessageFactory().createReply(
                    message,
                    ACLMessage.REFUSE,
                    new TimeWindowReservationResponse(
                            orderId, timeWindow.getId(), timeWindow.getStoreId(),
                            timeWindow.getStart(), timeWindow.getEnd(),
                            false, "Окно относится к другому магазину"
                    )
            ));
            return;
        }

        if (reservedOrderId != null && !reservedOrderId.equals(orderId)) {
            send(getMessageFactory().createReply(
                    message,
                    ACLMessage.REFUSE,
                    new TimeWindowReservationResponse(
                            orderId, timeWindow.getId(), timeWindow.getStoreId(),
                            timeWindow.getStart(), timeWindow.getEnd(),
                            false, "Временное окно уже занято заказом " + reservedOrderId
                    )
            ));
            return;
        }

        reservedOrderId = orderId;
        System.out.println(
                "[TimeWindow] Reserved " + timeWindow.getId()
                        + " (" + timeWindow.getStart() + "-" + timeWindow.getEnd() + ") for order " + orderId
        );

        send(getMessageFactory().createReply(
                message,
                ACLMessage.INFORM,
                new TimeWindowReservationResponse(
                        orderId, timeWindow.getId(), timeWindow.getStoreId(),
                        timeWindow.getStart(), timeWindow.getEnd(),
                        true, "Окно зарезервировано"
                )
        ));
    }

    private void handleRelease(ACLMessage message, TimeWindowReservationRequest req) {
        if (req != null && req.getOrderId() != null && req.getOrderId().equals(reservedOrderId)) {
            reservedOrderId = null;
            System.out.println(
                    "[TimeWindow] Released " + timeWindow.getId() + " for order " + req.getOrderId()
            );
        }
        send(getMessageFactory().createReply(
                message,
                ACLMessage.INFORM,
                new TimeWindowReservationResponse(
                        req != null ? req.getOrderId() : null,
                        timeWindow.getId(),
                        timeWindow.getStoreId(),
                        timeWindow.getStart(),
                        timeWindow.getEnd(),
                        false,
                        "Резерв окна снят"
                )
        ));
    }

    public TimeWindow getTimeWindow() {
        return timeWindow;
    }
}