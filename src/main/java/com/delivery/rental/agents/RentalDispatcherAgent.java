package com.delivery.rental.agents;

import com.delivery.communication.rental.*;
import com.delivery.rental.domain.RentalCar;
import com.fasterxml.jackson.databind.ObjectMapper;
import jade.core.AID;
import jade.core.behaviours.WakerBehaviour;
import jade.lang.acl.ACLMessage;
import jade.wrapper.AgentController;
import java.io.File;
import java.util.*;
import static com.delivery.communication.rental.RentalProtocol.*;

public class RentalDispatcherAgent extends RentalAgent {
    private final Map<AID, AgentController> cars = new LinkedHashMap<>();
    private final Map<String, Conversation> contracts = new HashMap<>();

    protected void setup() {
        var args = getArguments();
        @SuppressWarnings("unchecked")
        var ready = args != null && args.length > 0
                ? (java.util.concurrent.CompletableFuture<RentalCar[]>) args[0] : null;
        try {
            var file = new File(System.getProperty("rental.file", "data/input/rental-cars.json"));
            RentalCar[] fleet = new ObjectMapper().readValue(file, RentalCar[].class);
            for (RentalCar car : fleet) {
                String name = "rental-" + car.id();
                var agent = getContainerController().createNewAgent(name, RentalCarAgent.class.getName(),
                        new Object[]{car, getAID()});
                cars.put(new AID(name, AID.ISLOCALNAME), agent);
                agent.start();
            }
            listen(SERVICE);
            if (ready != null) ready.complete(fleet);
        } catch (Exception error) {
            if (ready != null) ready.completeExceptionally(error);
            System.err.println("Rental startup failed: " + error);
            doDelete();
        }
    }

    protected void handle(ACLMessage message, RentalProtocol type, String id) {
        AID sender = message.getSender();
        Conversation deal = contracts.get(id);
        if (type == RENTAL_REQUEST && deal == null) {
            var request = json.parsePayload(message, RentalRequest.class);
            if (!id.equals(request.id())) throw new IllegalArgumentException("Invalid request id");
            deal = new Conversation(sender, request);
            contracts.put(id, deal);
            deal.start();
        } else if (deal != null && sender.equals(deal.client)) {
            if (type == RENTAL_RELEASE_REQUEST) deal.release();
            if (type == RENTAL_REQUEST) deal.replay();
            if (type == RENTAL_STATUS_REQUEST) {
                if (deal.selected != null && !deal.closed) type.send(this, deal.selected, id, id);
                else RENTAL_STATUS_RESPONSE.send(this, sender, id, deal.closed ? "CLOSED" : "PENDING");
            }
        } else if (deal != null && cars.containsKey(sender)) {
            deal.receive(message, type);
        } else if (type == RENTAL_REQUEST || type == RENTAL_RELEASE_REQUEST || type == RENTAL_STATUS_REQUEST) {
            RENTAL_REJECTED.send(this, sender, id, "Unknown contract or owner");
        }
    }

    private class Conversation {
        final AID client;
        final RentalRequest request;
        final Set<AID> waiting = new HashSet<>(cars.keySet());
        final Map<AID, RentalOffer> offers = new LinkedHashMap<>();
        AID selected;
        RentalOffer confirmed;
        boolean closed;
        boolean releasing;

        Conversation(AID client, RentalRequest request) {
            this.client = client;
            this.request = request;
        }

        void start() {
            for (AID car : waiting) sendTo(RENTAL_QUERY, car, request);
            addBehaviour(new WakerBehaviour(RentalDispatcherAgent.this, 3000) {
                protected void onWake() {
                    if (!closed && selected == null) choose();
                }
            });
        }

        void sendTo(RentalProtocol type, AID receiver, Object body) {
            type.send(RentalDispatcherAgent.this, receiver, request.id(), body);
        }

        void choose() {
            waiting.clear();
            selected = offers.keySet().stream().min(Comparator
                    .comparing((AID car) -> offers.get(car).price())
                    .thenComparing(AID::getName)).orElse(null);
            if (selected == null) {
                closed = true;
                replay();
                return;
            }
            sendTo(RENTAL_RESERVATION_REQUEST, selected, request);
            AID candidate = selected;
            addBehaviour(new WakerBehaviour(RentalDispatcherAgent.this, 3000) {
                protected void onWake() {
                    if (!closed && confirmed == null && candidate.equals(selected)) {
                        release();
                        sendTo(RENTAL_REJECTED, client, "Confirmation timeout");
                    }
                }
            });
        }

        void receive(ACLMessage message, RentalProtocol type) {
            AID sender = message.getSender();
            if (closed) return;
            if ((type == RENTAL_OFFER || type == RENTAL_REJECTED) && waiting.remove(sender)) {
                if (type == RENTAL_OFFER) offers.put(sender, json.parsePayload(message, RentalOffer.class));
                if (waiting.isEmpty()) choose();
            } else if (sender.equals(selected)) {
                if (type == RENTAL_RELEASE_CONFIRMED && releasing) {
                    closed = true;
                    sendTo(RENTAL_RELEASE_CONFIRMED, client, request.id());
                } else if (type == RENTAL_STATUS_RESPONSE) {
                    sendTo(type, client, json.parsePayload(message, String.class));
                } else if (!releasing && confirmed == null) {
                    if (type == RENTAL_RESERVATION_CONFIRMED) {
                        confirmed = json.parsePayload(message, RentalOffer.class);
                        replay();
                    } else if (type == RENTAL_RESERVATION_FAILED) {
                        offers.remove(selected);
                        choose();
                    }
                }
            }
        }

        void replay() {
            if (closed || releasing) sendTo(RENTAL_REJECTED, client, "No active offer");
            else if (confirmed != null) sendTo(RENTAL_OFFER, client, confirmed);
        }

        void release() {
            releasing = true;
            if (selected == null || closed) {
                closed = true;
                sendTo(RENTAL_RELEASE_CONFIRMED, client, request.id());
            } else sendTo(RENTAL_RELEASE_REQUEST, selected, request.id());
        }
    }

    protected void takeDown() {
        for (AgentController agent : cars.values()) {
            try { agent.kill(); }
            catch (jade.wrapper.StaleProxyException stopped) { /* Container already stopped this car. */ }
        }
        super.takeDown();
    }
}
