package com.delivery.rental.agents;

import com.delivery.communication.MessageFactory;
import com.delivery.communication.rental.RentalProtocol;
import jade.core.Agent;
import jade.core.behaviours.CyclicBehaviour;
import jade.domain.DFService;
import jade.lang.acl.ACLMessage;

abstract class RentalAgent extends Agent {
    protected final MessageFactory json = new MessageFactory();

    protected void listen(String type) throws Exception {
        var entry = RentalProtocol.description(type);
        entry.setName(getAID());
        DFService.register(this, entry);
        addBehaviour(new CyclicBehaviour(this) {
            public void action() {
                ACLMessage message = receive();
                if (message == null) {
                    block();
                    return;
                }
                if (!"rental-v1".equals(message.getOntology()) || message.getConversationId() == null) return;
                try {
                    RentalProtocol type = RentalProtocol.valueOf(message.getProtocol());
                    if (type.matches(message))
                        RentalAgent.this.handle(message, type, message.getConversationId());
                } catch (RuntimeException error) {
                    System.err.println(getLocalName() + ": " + error);
                    RentalProtocol.RENTAL_REJECTED.send(myAgent, message.getSender(), message.getConversationId(), "Invalid request");
                }
            }
        });
    }

    protected abstract void handle(ACLMessage message, RentalProtocol type, String id);

    protected void takeDown() {
        try { DFService.deregister(this); }
        catch (Exception error) { System.err.println(error); }
    }
}
