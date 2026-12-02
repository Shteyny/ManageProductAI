package com.delivery.communication;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jade.core.AID;
import jade.lang.acl.ACLMessage;

import java.util.UUID;

/**
 * Фабрика ACL-сообщений с поддержкой протоколов, conversationId и JSON-сериализации.
 */
public class MessageFactory {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public String newConversationId() {
        return UUID.randomUUID().toString();
    }

    public ACLMessage createMessage(
            int performative,
            AID receiver,
            String protocol,
            Object payload
    ) {
        return createMessage(performative, receiver, protocol, newConversationId(), payload);
    }

    public ACLMessage createMessage(
            int performative,
            AID receiver,
            String protocol,
            String conversationId,
            Object payload
    ) {
        ACLMessage message = new ACLMessage(performative);
        if (receiver != null) {
            message.addReceiver(receiver);
        }
        message.setProtocol(protocol);
        message.setConversationId(conversationId != null ? conversationId : newConversationId());
        message.setContent(serializePayload(payload));
        return message;
    }

    public ACLMessage createRequest(AID receiver, String protocol, Object payload) {
        return createMessage(ACLMessage.REQUEST, receiver, protocol, payload);
    }

    public ACLMessage createRequest(AID receiver, String content) {
        ACLMessage message = new ACLMessage(ACLMessage.REQUEST);
        if (receiver != null) {
            message.addReceiver(receiver);
        }
        message.setContent(content != null ? content : "");
        return message;
    }

    public ACLMessage createInform(AID receiver, String protocol, Object payload) {
        return createMessage(ACLMessage.INFORM, receiver, protocol, payload);
    }

    public ACLMessage createReply(ACLMessage original, int performative, Object payload) {
        ACLMessage reply = original.createReply();
        reply.setPerformative(performative);
        if (original.getProtocol() != null) {
            reply.setProtocol(original.getProtocol());
        }
        reply.setContent(serializePayload(payload));
        return reply;
    }

    public <T> T parsePayload(ACLMessage message, Class<T> targetType) {
        if (message == null || message.getContent() == null || message.getContent().isBlank()) {
            return null;
        }
        try {
            return OBJECT_MAPPER.readValue(message.getContent(), targetType);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException(
                    "Не удалось десериализовать JSON из ACL-сообщения (protocol="
                            + message.getProtocol() + ", convId=" + message.getConversationId() + ")",
                    exception
            );
        }
    }

    private String serializePayload(Object payload) {
        if (payload == null) {
            return "";
        }
        if (payload instanceof String str) {
            return str;
        }
        try {
            return OBJECT_MAPPER.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException(
                    "Не удалось сериализовать содержимое ACL-сообщения в JSON",
                    exception
            );
        }
    }
}