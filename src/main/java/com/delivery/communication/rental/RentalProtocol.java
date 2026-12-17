package com.delivery.communication.rental;

import com.delivery.communication.MessageFactory;
import jade.core.*;
import jade.domain.*;
import jade.domain.FIPAAgentManagement.*;
import jade.lang.acl.ACLMessage;

public enum RentalProtocol {
    RENTAL_REQUEST(ACLMessage.REQUEST), RENTAL_QUERY(ACLMessage.CFP),
    RENTAL_OFFER(ACLMessage.PROPOSE), RENTAL_REJECTED(ACLMessage.REFUSE),
    RENTAL_RESERVATION_REQUEST(ACLMessage.REQUEST), RENTAL_RESERVATION_CONFIRMED(ACLMessage.CONFIRM),
    RENTAL_RESERVATION_FAILED(ACLMessage.FAILURE), RENTAL_RELEASE_REQUEST(ACLMessage.REQUEST),
    RENTAL_RELEASE_CONFIRMED(ACLMessage.CONFIRM), RENTAL_STATUS_REQUEST(ACLMessage.QUERY_REF),
    RENTAL_STATUS_RESPONSE(ACLMessage.INFORM);

    public static final String SERVICE = "rental-dispatcher";
    private final int performative;

    RentalProtocol(int performative) { this.performative = performative; }

    public boolean matches(ACLMessage message) {
        return name().equals(message.getProtocol()) && performative == message.getPerformative();
    }

    public void send(Agent from, AID to, String id, Object payload) {
        ACLMessage message = new MessageFactory().createMessage(performative, to, name(), id, payload);
        message.setOntology("rental-v1");
        message.setReplyWith(id + "/" + name());
        System.out.printf("[%s -> %s] %s %s%n", from.getLocalName(), to.getLocalName(), name(), id);
        from.send(message);
    }

    public static DFAgentDescription description(String type) {
        var description = new DFAgentDescription();
        var service = new ServiceDescription();
        service.setName(type);
        service.setType(type);
        description.addServices(service);
        return description;
    }

    public static AID find(Agent agent) throws FIPAException {
        String platform = System.getProperty("rental.platform.id");
        String endpoint = System.getProperty("rental.mtp.url");
        if (platform != null || endpoint != null) {
            if (platform == null || platform.isBlank() || endpoint == null || endpoint.isBlank()) {
                throw new IllegalStateException("Укажите rental.platform.id и rental.mtp.url вместе");
            }
            var dispatcher = new AID(SERVICE + "@" + platform, AID.ISGUID);
            dispatcher.addAddresses(endpoint);
            return dispatcher;
        }
        var matches = DFService.search(agent, description(SERVICE));
        return matches.length == 0 ? null : matches[0].getName();
    }
}
