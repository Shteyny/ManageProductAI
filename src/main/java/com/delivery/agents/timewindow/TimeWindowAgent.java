
package com.delivery.agents.timewindow;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.domain.enums.AgentType;
import com.delivery.communication.MessageTypes;
import com.delivery.services.scheduling.ReservationBook;
import com.delivery.services.scheduling.PlacementRules;
import com.delivery.communication.RequestRefusedException;
import com.delivery.domain.model.DeliveryAssignment;
import com.delivery.dto.scheduling.*;
import jade.lang.acl.ACLMessage;
import com.delivery.domain.model.TimeWindow;

/**
 * Агент временного окна доставки.
 *
 * Управляет отдельным временным интервалом.
 */
public class TimeWindowAgent extends AbstractDeliveryAgent {

    private TimeWindow timeWindow;
    private int startMinute;
    private int endMinute;
    private final ReservationBook reservations =
            new ReservationBook(Double.MAX_VALUE);

    @Override
    protected void onStart() throws Exception {
        timeWindow = getRequiredArgument(TimeWindow.class);

        startMinute = PlacementRules.minute(timeWindow.getStart());
        endMinute = PlacementRules.minute(timeWindow.getEnd());
        if (startMinute >= endMinute) throw new IllegalArgumentException("Некорректные границы временного окна.");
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
    }

    @Override
    protected boolean handleRequest(ACLMessage request) {
        String owner = request.getSender().getName();
        switch (request.getOntology()) {
            case MessageTypes.FIND_TIME_WINDOW -> inform(request, request.getOntology(),
                    new WindowOffer(timeWindow.getId(), timeWindow.getStoreId(), startMinute, endMinute,
                            reservations.occupied()));
            case MessageTypes.RESERVE_TIME_WINDOW -> {
                DeliveryAssignment assignment = messages.readContent(request, DeliveryAssignment.class);
                if (!timeWindow.getId().equals(assignment.timeWindowId())
                        || !timeWindow.getStoreId().equals(assignment.storeId())
                        || assignment.startMinute() < startMinute || assignment.endMinute() > endMinute) {
                    throw new RequestRefusedException("Назначение не соответствует магазину или временному окну.");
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

    public TimeWindow getTimeWindow() {
        return timeWindow;
    }
}
