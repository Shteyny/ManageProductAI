package com.delivery.agents.order;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.services.optimization.RouteAuction.Manifest;
import com.delivery.services.optimization.RouteAuction;
import com.delivery.services.optimization.RouteAuction.Offer;
import com.delivery.communication.MessageTypes;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.enums.OrderStatus;
import com.delivery.domain.model.Order;
import com.delivery.dto.OrderAssignmentResult;
import com.delivery.dto.StoreConstraintCheckRequest;
import com.delivery.dto.StoreConstraintCheckResponse;
import com.delivery.dto.TimeWindowReservationRequest;
import com.delivery.dto.TimeWindowReservationResponse;
import com.delivery.dto.VehicleReservationRequest;
import com.delivery.dto.VehicleReservationResponse;
import jade.core.AID;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;

import java.util.List;

/**
 * Агент отдельного заказа.
 *
 * Подбирает автомобиль, временное окно и согласует доставку с магазином.
 */
public class OrderAgent extends AbstractDeliveryAgent {

    private static final long RESPONSE_TIMEOUT_MS = 3_000L;

    private Order order;
    private OrderStatus status = OrderStatus.NEW;

    @Override
    protected Offer bid(RouteAuction auction) { return auction.orderBid(order); }

    @Override
    protected Runnable prepare(Manifest manifest) {
        if (manifest.stops().isEmpty()) return () -> status = OrderStatus.UNPLACED;
        if (manifest.stops().size() != 1) return null;
        var stop = manifest.stops().get(0);
        if (!order.getId().equals(stop.getOrderId()) || !order.getStoreId().equals(stop.getStoreId())
                || order.getQuantity() != stop.getQuantity()) return null;
        return () -> status = OrderStatus.ASSIGNED;
    }

    @Override
    protected void onStart() throws Exception {
        order = getRequiredArgument(Order.class);
        status = OrderStatus.NEW;

        registerInDirectory(AgentType.ORDER);

        System.out.println(
                "[Order] Initialized: "
                        + order.getId()
                        + " | Store: " + order.getStoreId()
                        + " | Quantity: " + order.getQuantity()
        );

        notifyDispatcherReady(AgentType.ORDER);
        if (datasetSuffix().isEmpty()) notifyDispatcherOrderAdded();
    }

    private void notifyDispatcherOrderAdded() {
        try {
            List<AID> dispatchers = findAgents(AgentType.DISPATCHER);
            for (AID dispatcher : dispatchers) {
                ACLMessage msg = getMessageFactory().createInform(
                        dispatcher,
                        MessageTypes.ADD_ORDER,
                        order
                );
                send(msg);
            }
        } catch (Exception ex) {
            System.err.println("[Order] Failed to notify dispatcher about order " + order.getId() + ": " + ex.getMessage());
        }
    }

    @Override
    protected void handleAclMessage(ACLMessage message) {
        if (message.getPerformative() == ACLMessage.REQUEST
                && MessageTypes.START_SCHEDULING.equals(message.getProtocol())) {

            OrderAssignmentResult result = tryAssignOrder();
            ACLMessage reply = getMessageFactory().createReply(
                    message,
                    ACLMessage.INFORM,
                    result
            );
            reply.setProtocol(MessageTypes.ORDER_ASSIGNMENT_RESULT);
            send(reply);
            return;
        }

        super.handleAclMessage(message);
    }

    private OrderAssignmentResult tryAssignOrder() {
        OrderAssignmentResult result = new OrderAssignmentResult();
        result.setOrderId(order.getId());
        result.setStoreId(order.getStoreId());
        result.setQuantity(order.getQuantity());
        result.setPriority(order.getPriority());

        try {
            List<AID> vehicles = findAgents(AgentType.VEHICLE);
            List<AID> timeWindows = findAgents(AgentType.TIME_WINDOW);
            List<AID> stores = findAgents(AgentType.STORE);

            AID reservedVehicleAid = null;
            VehicleReservationResponse reservedVehicle = null;

            for (AID vehicleAid : vehicles) {
                String convId = getMessageFactory().newConversationId();
                ACLMessage req = getMessageFactory().createMessage(
                        ACLMessage.REQUEST,
                        vehicleAid,
                        MessageTypes.RESERVE_VEHICLE,
                        convId,
                        new VehicleReservationRequest(order.getId(), order.getQuantity())
                );
                send(req);

                ACLMessage resp = awaitReply(convId);
                if (resp != null && resp.getPerformative() == ACLMessage.INFORM) {
                    VehicleReservationResponse parsed = getMessageFactory()
                            .parsePayload(resp, VehicleReservationResponse.class);
                    if (parsed != null && parsed.isReserved()) {
                        reservedVehicleAid = vehicleAid;
                        reservedVehicle = parsed;
                        break;
                    }
                }
            }

            if (reservedVehicleAid == null) {
                status = OrderStatus.UNPLACED;
                result.setStatus(status);
                result.setReason("Не найден доступный автомобиль с достаточной вместимостью");
                return result;
            }

            AID reservedWindowAid = null;
            TimeWindowReservationResponse reservedWindow = null;

            for (AID twAid : timeWindows) {
                String convId = getMessageFactory().newConversationId();
                ACLMessage req = getMessageFactory().createMessage(
                        ACLMessage.REQUEST,
                        twAid,
                        MessageTypes.RESERVE_TIME_WINDOW,
                        convId,
                        new TimeWindowReservationRequest(order.getId(), order.getStoreId())
                );
                send(req);

                ACLMessage resp = awaitReply(convId);
                if (resp != null && resp.getPerformative() == ACLMessage.INFORM) {
                    TimeWindowReservationResponse parsed = getMessageFactory()
                            .parsePayload(resp, TimeWindowReservationResponse.class);
                    if (parsed != null && parsed.isReserved()) {
                        reservedWindowAid = twAid;
                        reservedWindow = parsed;
                        break;
                    }
                }
            }

            if (reservedWindowAid == null) {
                releaseVehicle(reservedVehicleAid);
                status = OrderStatus.UNPLACED;
                result.setStatus(status);
                result.setReason("Не найдено свободное временное окно для магазина " + order.getStoreId());
                return result;
            }

            boolean storeApproved = false;
            for (AID storeAid : stores) {
                String convId = getMessageFactory().newConversationId();
                ACLMessage req = getMessageFactory().createMessage(
                        ACLMessage.REQUEST,
                        storeAid,
                        MessageTypes.CHECK_STORE_CONSTRAINTS,
                        convId,
                        new StoreConstraintCheckRequest(
                                order.getId(),
                                order.getStoreId(),
                                order.getQuantity(),
                                reservedWindow.getTimeWindowId()
                        )
                );
                send(req);

                ACLMessage resp = awaitReply(convId);
                if (resp != null && resp.getPerformative() == ACLMessage.INFORM) {
                    StoreConstraintCheckResponse parsed = getMessageFactory()
                            .parsePayload(resp, StoreConstraintCheckResponse.class);
                    if (parsed != null && parsed.isAllowed()) {
                        storeApproved = true;
                        break;
                    }
                }
            }

            if (!storeApproved) {
                releaseTimeWindow(reservedWindowAid);
                releaseVehicle(reservedVehicleAid);
                status = OrderStatus.UNPLACED;
                result.setStatus(status);
                result.setReason("Магазин отклонил доставку по ограничениям");
                return result;
            }

            status = OrderStatus.ASSIGNED;
            result.setStatus(status);
            result.setVehicleId(reservedVehicle.getVehicleId());
            result.setTimeWindowId(reservedWindow.getTimeWindowId());
            result.setWindowStart(reservedWindow.getStart());
            result.setWindowEnd(reservedWindow.getEnd());
            result.setReason("Назначение согласовано");

            System.out.println(
                    "[Order] Assigned " + order.getId()
                            + " -> vehicle=" + result.getVehicleId()
                            + ", window=" + result.getTimeWindowId()
                            + " (" + result.getWindowStart() + "-" + result.getWindowEnd() + ")"
            );
            return result;

        } catch (Exception ex) {
            status = OrderStatus.UNPLACED;
            result.setStatus(status);
            result.setReason("Ошибка при согласовании заказа: " + ex.getMessage());
            return result;
        }
    }

    private ACLMessage awaitReply(String conversationId) {
        MessageTemplate template = MessageTemplate.MatchConversationId(conversationId);
        return blockingReceive(template, RESPONSE_TIMEOUT_MS);
    }

    private void releaseVehicle(AID vehicleAid) {
        ACLMessage release = getMessageFactory().createRequest(
                vehicleAid,
                MessageTypes.RELEASE_VEHICLE,
                new VehicleReservationRequest(order.getId(), order.getQuantity())
        );
        send(release);
    }

    private void releaseTimeWindow(AID timeWindowAid) {
        ACLMessage release = getMessageFactory().createRequest(
                timeWindowAid,
                MessageTypes.RELEASE_TIME_WINDOW,
                new TimeWindowReservationRequest(order.getId(), order.getStoreId())
        );
        send(release);
    }

    public Order getOrder() {
        return order;
    }

    public OrderStatus getStatus() {
        return status;
    }
}
