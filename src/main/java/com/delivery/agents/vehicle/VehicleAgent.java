package com.delivery.agents.vehicle;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.services.optimization.RouteAuction.Manifest;
import com.delivery.services.optimization.RouteAuction;
import com.delivery.services.optimization.RouteAuction.Offer;
import com.delivery.communication.MessageTypes;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.model.Vehicle;
import com.delivery.dto.VehicleReservationRequest;
import com.delivery.dto.VehicleReservationResponse;
import jade.core.AID;
import jade.lang.acl.ACLMessage;

import com.delivery.services.scheduling.VehicleCalendar;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Агент автомобиля.
 *
 * Контролирует вместимость, доступность и резервирование автомобиля.
 */
public class VehicleAgent extends AbstractDeliveryAgent {

    private Vehicle vehicle;
    private double remainingCapacity;
    private final Map<String, Double> reservedByOrder = new HashMap<>();

    @Override
    protected Offer bid(RouteAuction auction) { return auction.vehicleBid(vehicle); }

    @Override
    protected Runnable prepare(Manifest manifest) {
        var calendar = new VehicleCalendar();
        var next = new HashMap<String, Double>();
        double load = 0, volume = 0;
        for (int i = 0; i < manifest.stops().size(); i++) {
            var stop = manifest.stops().get(i);
            var order = manifest.orders().get(i);
            if (!vehicle.getAvailable() || !vehicle.getId().equals(stop.getVehicleId())
                    || !vehicle.supports(order) || next.put(stop.getOrderId(), stop.getQuantity()) != null
                    || vehicle.rental != null && vehicle.rental.end() <= System.currentTimeMillis()) return null;
            if (stop.getWindowStart() == null || stop.getWindowEnd() == null) return null;
            if (!calendar.reserve(LocalTime.parse(stop.getWindowStart().trim()),
                    LocalTime.parse(stop.getWindowEnd().trim()))) return null;
            load += stop.getQuantity();
            volume += order.volume;
        }
        if (load > vehicle.getCapacity() || volume > vehicle.volume) return null;
        double free = vehicle.getCapacity() - load;
        return () -> {
            reservedByOrder.clear();
            reservedByOrder.putAll(next);
            remainingCapacity = free;
        };
    }

    @Override
    protected void onStart() throws Exception {
        vehicle = getRequiredArgument(Vehicle.class);
        remainingCapacity = vehicle.getCapacity();

        registerInDirectory(AgentType.VEHICLE);

        System.out.println(
                "[Vehicle] Initialized: "
                        + vehicle.getId()
                        + " | Capacity: " + vehicle.getCapacity()
                        + " | Available: " + vehicle.getAvailable()
        );

        notifyDispatcherReady(AgentType.VEHICLE);
        if (datasetSuffix().isEmpty()) notifyDispatcherVehicleAdded();
    }

    private void notifyDispatcherVehicleAdded() {
        try {
            List<AID> dispatchers = findAgents(AgentType.DISPATCHER);
            for (AID dispatcher : dispatchers) {
                ACLMessage msg = getMessageFactory().createInform(
                        dispatcher,
                        MessageTypes.ADD_VEHICLE,
                        vehicle
                );
                send(msg);
            }
        } catch (Exception ex) {
            System.err.println("[Vehicle] Failed to notify dispatcher about vehicle " + vehicle.getId() + ": " + ex.getMessage());
        }
    }

    @Override
    protected void handleAclMessage(ACLMessage message) {
        String protocol = message.getProtocol();

        if (MessageTypes.RESERVE_VEHICLE.equals(protocol)) {
            VehicleReservationRequest req = getMessageFactory()
                    .parsePayload(message, VehicleReservationRequest.class);
            handleReserve(message, req);
            return;
        }

        if (MessageTypes.RELEASE_VEHICLE.equals(protocol)) {
            VehicleReservationRequest req = getMessageFactory()
                    .parsePayload(message, VehicleReservationRequest.class);
            handleRelease(message, req);
            return;
        }

        super.handleAclMessage(message);
    }

    private void handleReserve(ACLMessage message, VehicleReservationRequest req) {
        String orderId = req != null ? req.getOrderId() : "unknown";
        double qty = req != null ? req.getQuantity() : 0.0;

        if (!Boolean.TRUE.equals(vehicle.getAvailable())) {
            send(getMessageFactory().createReply(
                    message,
                    ACLMessage.REFUSE,
                    new VehicleReservationResponse(
                            orderId, vehicle.getId(), false, remainingCapacity, "Автомобиль недоступен"
                    )
            ));
            return;
        }

        if (qty <= 0 || qty > remainingCapacity) {
            send(getMessageFactory().createReply(
                    message,
                    ACLMessage.REFUSE,
                    new VehicleReservationResponse(
                            orderId, vehicle.getId(), false, remainingCapacity,
                            "Недостаточно вместимости (требуется=" + qty + ", свободно=" + remainingCapacity + ")"
                    )
            ));
            return;
        }

        Double previous = reservedByOrder.remove(orderId);
        if (previous != null) {
            remainingCapacity += previous;
        }

        remainingCapacity -= qty;
        reservedByOrder.put(orderId, qty);

        System.out.println(
                "[Vehicle] Reserved " + qty + " on " + vehicle.getId()
                        + " for order " + orderId + " (remaining=" + remainingCapacity + ")"
        );

        send(getMessageFactory().createReply(
                message,
                ACLMessage.INFORM,
                new VehicleReservationResponse(
                        orderId, vehicle.getId(), true, remainingCapacity, "Зарезервировано"
                )
        ));
    }

    private void handleRelease(ACLMessage message, VehicleReservationRequest req) {
        if (req != null && req.getOrderId() != null) {
            Double released = reservedByOrder.remove(req.getOrderId());
            if (released != null) {
                remainingCapacity += released;
                System.out.println(
                        "[Vehicle] Released " + released + " on " + vehicle.getId()
                                + " for order " + req.getOrderId() + " (remaining=" + remainingCapacity + ")"
                );
            }
        }
        send(getMessageFactory().createReply(
                message,
                ACLMessage.INFORM,
                new VehicleReservationResponse(
                        req != null ? req.getOrderId() : null,
                        vehicle.getId(),
                        false,
                        remainingCapacity,
                        "Резерв снят"
                )
        ));
    }

    public Vehicle getVehicle() {
        return vehicle;
    }
}
