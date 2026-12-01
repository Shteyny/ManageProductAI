
package com.delivery.agents.vehicle;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.domain.enums.AgentType;
import com.delivery.communication.MessageTypes;
import com.delivery.services.scheduling.ReservationBook;
import com.delivery.communication.RequestRefusedException;
import com.delivery.domain.model.DeliveryAssignment;
import com.delivery.dto.scheduling.*;
import jade.lang.acl.ACLMessage;
import com.delivery.domain.model.Vehicle;

/**
 * Агент автомобиля.
 *
 * Контролирует характеристики и доступность автомобиля.
 */
public class VehicleAgent extends AbstractDeliveryAgent {

    private Vehicle vehicle;
    private ReservationBook reservations;

    @Override
    protected void onStart() throws Exception {
        vehicle = getRequiredArgument(Vehicle.class);

        reservations = new ReservationBook(vehicle.getCapacity());
        registerInDirectory(AgentType.VEHICLE);

        System.out.println(
                "[Vehicle] Initialized: "
                        + vehicle.getId()
                        + " | Capacity: " + vehicle.getCapacity()
                        + " | Available: " + vehicle.getAvailable()
        );
    }

    @Override
    protected boolean handleRequest(ACLMessage request) {
        String owner = request.getSender().getName();
        switch (request.getOntology()) {
            case MessageTypes.FIND_VEHICLE -> inform(request, request.getOntology(),
                    new VehicleOffer(vehicle.getId(), vehicle.getAvailable(),
                            reservations.remainingCapacity(), reservations.occupied()));
            case MessageTypes.RESERVE_VEHICLE -> {
                DeliveryAssignment assignment = messages.readContent(request, DeliveryAssignment.class);
                if (!vehicle.getAvailable() || !vehicle.getId().equals(assignment.vehicleId())) {
                    throw new RequestRefusedException("Автомобиль недоступен или указан неверный ID.");
                }
                reservations.reserve(owner, assignment);
                inform(request, request.getOntology(), new ReservationKey(assignment.reservationId()));
            }
            case MessageTypes.CONFIRM_RESERVATION, MessageTypes.RELEASE_RESERVATION -> {
                ReservationKey key = messages.readContent(request, ReservationKey.class);
                if (MessageTypes.CONFIRM_RESERVATION.equals(request.getOntology())) {
                    reservations.confirm(owner, key.reservationId());
                } else {
                    reservations.release(owner, key.reservationId());
                }
                inform(request, request.getOntology(), key);
            }
            default -> { return false; }
        }
        return true;
    }

    public Vehicle getVehicle() {
        return vehicle;
    }
}
