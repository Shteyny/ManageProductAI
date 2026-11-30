package com.delivery.dto;

/** Метаданные агента для внутреннего реестра диспетчера. */
public class AgentRegistrationData {
    private String localName;
    private String agentType;
    private String serviceName;

    public AgentRegistrationData() {}
    public AgentRegistrationData(String localName, String agentType, String serviceName) {
        this.localName = localName;
        this.agentType = agentType;
        this.serviceName = serviceName;
    }
    public String getLocalName() { return localName; }
    public void setLocalName(String localName) { this.localName = localName; }
    public String getAgentType() { return agentType; }
    public void setAgentType(String agentType) { this.agentType = agentType; }
    public String getServiceName() { return serviceName; }
    public void setServiceName(String serviceName) { this.serviceName = serviceName; }
}
