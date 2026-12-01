package com.delivery.infrastructure.jade;

import jade.core.Agent;
import jade.content.lang.sl.SLCodec;
import jade.content.onto.basic.Action;
import jade.domain.JADEAgentManagement.JADEManagementOntology;
import jade.domain.JADEAgentManagement.ShutdownPlatform;
import jade.lang.acl.ACLMessage;

/** Штатный запрос AMS о завершении собственной платформы, включая её системные агенты. */
public class PlatformShutdownAgent extends Agent {
    @Override protected void setup() {
        try {
            var codec = new SLCodec();
            getContentManager().registerLanguage(codec);
            getContentManager().registerOntology(JADEManagementOntology.getInstance());
            ACLMessage request = new ACLMessage(ACLMessage.REQUEST);
            request.addReceiver(getAMS());
            request.setLanguage(codec.getName());
            request.setOntology(JADEManagementOntology.getInstance().getName());
            getContentManager().fillContent(request, new Action(getAMS(), new ShutdownPlatform()));
            send(request);
        } catch (Exception exception) { throw new IllegalStateException("Не удалось запросить остановку платформы.", exception); }
        finally { doDelete(); }
    }
}
