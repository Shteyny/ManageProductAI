package com.delivery.communication;

import jade.core.AID;
import jade.core.Agent;
import jade.core.behaviours.Behaviour;
import jade.lang.acl.ACLMessage;
import jade.lang.acl.MessageTemplate;
import java.util.function.Consumer;
import java.util.concurrent.TimeUnit;

/** Один неблокирующий ACL-запрос; не забирает ответы других диалогов. */
public class AclRequestBehaviour extends Behaviour {
    private final AID receiver;
    private final ACLMessage request;
    private final long timeoutMillis;
    private final Consumer<ACLMessage> onReply;
    private final Consumer<String> onFailure;
    private final MessageTemplate template;
    private long deadline;
    private boolean finished;

    public AclRequestBehaviour(Agent agent, AID receiver, String type, Object payload, long timeoutMillis,
                               Consumer<ACLMessage> onReply, Consumer<String> onFailure) {
        super(agent);
        this.receiver = receiver;
        this.request = new MessageFactory().createRequest(receiver, type, payload, timeoutMillis);
        this.timeoutMillis = timeoutMillis;
        this.onReply = onReply;
        this.onFailure = onFailure;
        template = MessageTemplate.and(MessageTemplate.MatchProtocol(MessageTypes.PROTOCOL),
                MessageTemplate.and(MessageTemplate.MatchConversationId(request.getConversationId()),
                        MessageTemplate.and(MessageTemplate.MatchInReplyTo(request.getReplyWith()),
                                MessageTemplate.MatchSender(receiver))));
    }

    @Override public void onStart() {
        deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        myAgent.send(request);
    }

    @Override public void action() {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) {
            finished = true;
            onFailure.accept("Тайм-аут " + request.getOntology() + ": " + receiver.getLocalName());
            return;
        }
        ACLMessage reply = myAgent.receive(template);
        if (reply == null) {
            block(Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
            return;
        }
        finished = true;
        onReply.accept(reply);
    }

    @Override public boolean done() { return finished; }
}
