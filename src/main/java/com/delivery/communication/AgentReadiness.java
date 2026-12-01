package com.delivery.communication;

import com.delivery.domain.enums.AgentType;

/** Подтверждение завершения setup() и регистрации сервиса в DF. */
public record AgentReadiness(AgentType agentType, String serviceType) {}
