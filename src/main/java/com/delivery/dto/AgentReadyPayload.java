package com.delivery.dto;

/**
 * Данные о готовности агента к работе после завершения setup()/onStart().
 */
public class AgentReadyPayload {
    private String localName;
    private String agentType;

    public AgentReadyPayload() {
    }

    public AgentReadyPayload(String localName, String agentType) {
        this.localName = localName;
        this.agentType = agentType;
    }

    public String getLocalName() {
        return localName;
    }

    public void setLocalName(String localName) {
        this.localName = localName;
    }

    public String getAgentType() {
        return agentType;
    }

    public void setAgentType(String agentType) {
        this.agentType = agentType;
    }
}