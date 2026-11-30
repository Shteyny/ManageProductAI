
package com.delivery.domain.enums;

/**
 * Типы агентов мультиагентной системы доставки.
 *
 * serviceType используется для поиска агентов в JADE DF.
 */
public enum AgentType {

    DISPATCHER("delivery-dispatcher"),
    STORE("delivery-store"),
    ORDER("delivery-order"),
    VEHICLE("delivery-vehicle"),
    TIME_WINDOW("delivery-time-window"),
    OPTIMIZER("delivery-optimizer");

    private final String serviceType;

    AgentType(String serviceType) {
        this.serviceType = serviceType;
    }

    public String getServiceType() {
        return serviceType;
    }
}
