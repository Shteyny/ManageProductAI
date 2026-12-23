package com.delivery.agents.optimizer;

import com.delivery.agents.base.AbstractDeliveryAgent;
import com.delivery.communication.MessageTypes;
import com.delivery.domain.enums.AgentType;
import com.delivery.domain.model.*;
import com.delivery.dto.*;
import com.delivery.infrastructure.jade.AgentFactory;
import com.delivery.services.optimization.ObjectiveFunction;
import com.delivery.services.optimization.RouteAuction;
import com.delivery.services.validation.ConstraintValidationService;
import jade.core.AID;
import jade.lang.acl.*;
import java.util.*;
import static com.delivery.services.optimization.RouteAuction.*;
import static jade.lang.acl.ACLMessage.*;

public class OptimizerAgent extends AbstractDeliveryAgent {
    private final ObjectiveFunction objective = new ObjectiveFunction();
    private final ConstraintValidationService validator = new ConstraintValidationService();
    private final AgentFactory names = new AgentFactory();

    @Override
    protected void onStart() throws Exception {
        registerInDirectory(AgentType.OPTIMIZER);
        notifyDispatcherReady(AgentType.OPTIMIZER);
    }

    @Override
    protected void handleAclMessage(ACLMessage message) {
        if (message.getPerformative() != REQUEST || !MessageTypes.OPTIMIZE_PLAN.equals(message.getProtocol())) return;
        var input = getMessageFactory().parsePayload(message, OptimizationRequest.class);
        var result = new Auction(input).run();
        send(getMessageFactory().createReply(message, INFORM, result));
    }

    private final class Auction {
        final OptimizationRequest input;
        final InitializationData data;
        final Map<AID,List<OrderAssignmentResult>> assignments = new LinkedHashMap<>();
        final Map<String,Order> orders = new HashMap<>();
        final Set<AID> bidders = new LinkedHashSet<>();
        final long deadline = System.currentTimeMillis() + 12000;
        int proposals;
        int refusals;

        Auction(OptimizationRequest input) {
            this.input = input;
            data = input.getData();
            for (var v : data.getVehicles()) bidders.add(aid("vehicle", v.getId()));
            for (var o : data.getOrders()) {
                orders.put(o.getId(), o);
                bidders.add(aid("order", o.getId()));
            }
            bidders.forEach(a -> assignments.put(a, new ArrayList<>()));
            for (var t : data.getTimeWindows()) assignments.put(aid("time-window", t.getId()), new ArrayList<>());
            for (var s : data.getStores()) assignments.put(aid("store", s.getId()), new ArrayList<>());
        }

        AID aid(String type, String id) {
            return new AID(names.buildLocalName(type, id) + input.getSuffix(), AID.ISLOCALNAME);
        }

        void transmit(AID to, int act, String protocol, String id, Object payload) {
            send(getMessageFactory().createMessage(act, to, protocol, id, payload));
        }

        Map<AID,ACLMessage> collect(Set<AID> expected, String protocol, String id) {
            var replies = new LinkedHashMap<AID,ACLMessage>();
            var template = MessageTemplate.and(MessageTemplate.MatchProtocol(protocol),
                    MessageTemplate.MatchConversationId(id));
            long until = Math.min(deadline, System.currentTimeMillis() + 4000);
            while (replies.size() < expected.size()) {
                long left = until - System.currentTimeMillis();
                if (left <= 0) break;
                var reply = blockingReceive(template, left);
                if (reply == null) break;
                if (expected.contains(reply.getSender())) replies.putIfAbsent(reply.getSender(), reply);
            }
            return replies;
        }

        boolean round(int number) {
            String id = getMessageFactory().newConversationId();
            for (var a : bidders) transmit(a, CFP, BID, id, input);
            var replies = collect(bidders, BID, id);
            var initial = objective.evaluate(input.getPlan(), data);
            var waiting = input.getPlan().getUnassignedOrders().stream()
                    .map(OrderAssignmentResult::getOrderId).collect(java.util.stream.Collectors.toSet());
            int fewest = waiting.size();
            double best = initial.getTotal();
            double cost = initial.getW();
            AID winner = null;
            Offer selected = null;
            for (var a : bidders) {
                var reply = replies.get(a);
                if (reply == null) continue;
                if (reply.getPerformative() == REFUSE) refusals++;
                if (reply.getPerformative() != PROPOSE) continue;
                proposals++;
                var offer = getMessageFactory().parsePayload(reply, Offer.class);
                var plan = offer.plan();
                int remaining = plan.getUnassignedOrders().size();
                if (remaining > fewest || plan.getUnassignedOrders().stream().anyMatch(s -> !waiting.contains(s.getOrderId()))
                        || !validator.validatePlan(plan, data).isValid()) continue;
                var score = objective.evaluate(plan, data);
                boolean improves = score.getW() < cost || score.getW() == cost && score.getTotal() < best - 1e-9;
                if (score.getW() == offer.cost() && (remaining < fewest || improves
                        && (remaining < waiting.size() || score.getTotal() < initial.getTotal() - 1e-9))) {
                    fewest = remaining;
                    cost = score.getW();
                    best = score.getTotal();
                    winner = a;
                    selected = offer;
                }
            }
            for (var reply : replies.values()) {
                if (reply.getPerformative() == PROPOSE)
                    send(getMessageFactory().createReply(reply, reply.getSender().equals(winner)
                            ? ACCEPT_PROPOSAL : REJECT_PROPOSAL, "Round " + number));
            }
            System.out.printf("[Auction] Round %d: %d/%d replies, %s%n", number, replies.size(),
                    bidders.size(), selected == null ? "no improvement" : selected.change());
            if (selected == null) return false;
            input.setPlan(selected.plan());
            return true;
        }

        void commit() {
            for (var route : input.getPlan().getRoutes()) {
                for (var stop : route.getAssignments()) {
                    assignments.get(aid("order", stop.getOrderId())).add(stop);
                    assignments.get(aid("vehicle", route.getVehicleId())).add(stop);
                    assignments.get(aid("store", stop.getStoreId())).add(stop);
                    assignments.get(aid("time-window", stop.getTimeWindowId())).add(stop);
                }
            }
            String id = getMessageFactory().newConversationId();
            assignments.forEach((a, stops) -> transmit(a, REQUEST, PREPARE, id,
                    new Manifest(stops, stops.stream().map(s -> orders.get(s.getOrderId())).toList())));
            var peers = assignments.keySet();
            var votes = collect(peers, PREPARE, id);
            if (votes.size() != peers.size() || votes.values().stream().anyMatch(v -> v.getPerformative() != AGREE)) {
                peers.forEach(a -> transmit(a, ACLMessage.CANCEL, RouteAuction.CANCEL, id, id));
                throw new IllegalStateException("Assignment not approved by all participants");
            }
            peers.forEach(a -> transmit(a, REQUEST, COMMIT, id, id));
            var confirmations = collect(peers, COMMIT, id);
            if (confirmations.size() != peers.size() || confirmations.values().stream().anyMatch(v -> v.getPerformative() != CONFIRM))
                throw new IllegalStateException("Missing assignment confirmation");
        }

        OptimizationResult run() {
            var result = new OptimizationResult();
            result.setInitialScore(objective.evaluate(input.getPlan(), data));
            int waiting = input.getPlan().getUnassignedOrders().size();
            int rounds = 0, accepted = 0;
            while (rounds < 12 + waiting && System.currentTimeMillis() + 6000 < deadline) {
                rounds++;
                if (!round(rounds)) break;
                accepted++;
            }
            commit();
            input.getPlan().setStatus("OPTIMIZED");
            result.setOptimizedPlan(input.getPlan());
            result.setFinalScore(objective.evaluate(input.getPlan(), data));
            result.setIterationsPerformed(rounds);
            result.setAcceptedImprovements(accepted);
            result.setSummary("Rounds=" + rounds + ", proposals=" + proposals + ", refusals=" + refusals
                    + ", accepted=" + accepted + ", confirmed=" + assignments.size()
                    + ", placed=" + (waiting - input.getPlan().getUnassignedOrders().size())
                    + ", pending=" + input.getPlan().getUnassignedOrders().size());
            System.out.println("[Auction] " + result.getSummary());
            return result;
        }
    }
}
