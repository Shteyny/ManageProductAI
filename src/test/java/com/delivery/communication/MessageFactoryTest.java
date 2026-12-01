package com.delivery.communication;

import com.delivery.domain.enums.AgentType;
import jade.core.AID;
import jade.lang.acl.ACLMessage;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MessageFactoryTest {
    private final MessageFactory factory = new MessageFactory();

    @Test
    void replyPreservesRequestCorrelationAndRoundTripsJson() {
        ACLMessage request = factory.createRequest(new AID("vehicle@platform", AID.ISGUID),
                MessageTypes.READY_REQUEST, Map.of(), 1000);
        request.setSender(new AID("dispatcher@platform", AID.ISGUID));
        ACLMessage reply = factory.createReply(request, ACLMessage.INFORM, MessageTypes.AGENT_READY,
                new AgentReadiness(AgentType.VEHICLE, AgentType.VEHICLE.getServiceType()));
        assertEquals(request.getConversationId(), reply.getConversationId());
        assertEquals(request.getReplyWith(), reply.getInReplyTo());
        assertEquals(request.getSender(), reply.getAllReceiver().next());
        assertEquals(MessageTypes.PROTOCOL, reply.getProtocol());
        assertEquals(AgentType.VEHICLE, factory.readContent(reply, AgentReadiness.class).agentType());
        ACLMessage next = factory.createRequest(new AID("vehicle@platform", AID.ISGUID),
                MessageTypes.PING, Map.of(), 1000);
        assertNotEquals(request.getReplyWith(), next.getReplyWith());
        assertNotEquals(request.getConversationId(), next.getConversationId());
    }

    @Test
    void rejectsMalformedMissingAndNullPayloads() {
        ACLMessage message = new ACLMessage(ACLMessage.INFORM);
        message.setLanguage(MessageFactory.LANGUAGE);
        for (String content : new String[]{"{broken", "null", null}) {
            message.setContent(content);
            assertThrows(IllegalArgumentException.class,
                    () -> factory.readContent(message, AgentReadiness.class));
        }
        message.setContent("{}");
        message.setLanguage("text/plain");
        assertThrows(IllegalArgumentException.class,
                () -> factory.readContent(message, AgentReadiness.class));
    }
}
