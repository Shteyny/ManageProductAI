package com.delivery.communication;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jade.core.AID;
import jade.lang.acl.ACLMessage;

import java.util.Date;
import java.util.UUID;

/** JSON-конверт delivery-v1; ответы сохраняют conversation-id и in-reply-to. */
public class MessageFactory {
    public static final String LANGUAGE = "application/json";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public ACLMessage createRequest(AID receiver, String type, Object payload, long timeoutMillis) {
        if (receiver == null || type == null || type.isBlank() || timeoutMillis <= 0) {
            throw new IllegalArgumentException("Нужны получатель, тип и положительный тайм-аут.");
        }
        ACLMessage message = new ACLMessage(ACLMessage.REQUEST);
        message.addReceiver(receiver);
        message.setProtocol(MessageTypes.PROTOCOL);
        message.setLanguage(LANGUAGE);
        message.setOntology(type);
        message.setConversationId(UUID.randomUUID().toString());
        message.setReplyWith(UUID.randomUUID().toString());
        message.setReplyByDate(new Date(System.currentTimeMillis() + timeoutMillis));
        setContent(message, payload);
        return message;
    }

    public ACLMessage createReply(ACLMessage request, int performative, String type, Object payload) {
        ACLMessage reply = request.createReply();
        reply.setPerformative(performative);
        reply.setProtocol(MessageTypes.PROTOCOL);
        reply.setLanguage(LANGUAGE);
        reply.setOntology(type);
        setContent(reply, payload);
        return reply;
    }

    public <T> T readContent(ACLMessage message, Class<T> type) {
        try {
            if (!LANGUAGE.equals(message.getLanguage()) || message.getContent() == null) {
                throw new IllegalArgumentException("Ожидалось JSON-содержимое сообщения.");
            }
            T payload = MAPPER.readValue(message.getContent(), type);
            if (payload == null) {
                throw new IllegalArgumentException("Содержимое сообщения не должно быть null.");
            }
            return payload;
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Некорректное JSON-содержимое сообщения.", exception);
        }
    }

    private void setContent(ACLMessage message, Object payload) {
        try {
            message.setContent(MAPPER.writeValueAsString(payload));
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Не удалось сериализовать ACL-содержимое.", exception);
        }
    }
}
