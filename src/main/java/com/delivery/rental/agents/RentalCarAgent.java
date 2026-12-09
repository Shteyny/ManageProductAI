package com.delivery.rental.agents;

import com.delivery.communication.rental.*;
import com.delivery.rental.domain.RentalCar;
import com.delivery.rental.services.RentalReservationService;
import jade.core.AID;
import jade.lang.acl.ACLMessage;
import static com.delivery.communication.rental.RentalProtocol.*;

public class RentalCarAgent extends RentalAgent {
    private RentalReservationService calendar;
    private AID dispatcher;

    protected void setup() {
        calendar = new RentalReservationService((RentalCar) getArguments()[0]);
        dispatcher = (AID) getArguments()[1];
        try { listen("rental-car"); }
        catch (Exception error) {
            System.err.println(error);
            doDelete();
        }
    }

    protected void handle(ACLMessage message, RentalProtocol type, String id) {
        if (!dispatcher.equals(message.getSender())) return;
        switch (type) {
            case RENTAL_QUERY, RENTAL_RESERVATION_REQUEST -> {
                RentalRequest request = json.parsePayload(message, RentalRequest.class);
                if (!id.equals(request.id())) throw new IllegalArgumentException("Invalid id");
                boolean confirm = type == RENTAL_RESERVATION_REQUEST;
                RentalOffer offer = confirm ? calendar.reserve(request) : calendar.quote(request);
                RentalProtocol response = confirm ? RENTAL_RESERVATION_CONFIRMED : RENTAL_OFFER;
                if (offer == null) response = confirm ? RENTAL_RESERVATION_FAILED : RENTAL_REJECTED;
                response.send(this, dispatcher, id, offer);
            }
            case RENTAL_RELEASE_REQUEST -> {
                calendar.release(id);
                RENTAL_RELEASE_CONFIRMED.send(this, dispatcher, id, id);
            }
            case RENTAL_STATUS_REQUEST -> RENTAL_STATUS_RESPONSE.send(this, dispatcher, id, calendar.status(System.currentTimeMillis()));
            default -> { }
        }
    }
}
