package com.delivery.communication;

import jade.core.AID;
import jade.lang.acl.ACLMessage;

/** Фабрика ACL-сообщений. */
public class MessageFactory {
    public ACLMessage createRequest(AID receiver, String content) {
        ACLMessage message = new ACLMessage(ACLMessage.REQUEST);
        message.addReceiver(receiver);
        message.setContent(content);
        return message;
    }
}
