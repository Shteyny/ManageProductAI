package com.delivery.communication;

/** Имена типов сообщений прикладного протокола. */
public final class MessageTypes {
    public static final String PROTOCOL = "delivery-v1";
    public static final String READY_REQUEST = "READY_REQUEST";
    public static final String AGENT_READY = "AGENT_READY";
    public static final String PING = "PING";
    public static final String PONG = "PONG";
    public static final String ERROR = "ERROR";
    public static final String REGISTER_AGENT = "REGISTER_AGENT";
    public static final String FIND_VEHICLE = "FIND_VEHICLE";
    public static final String RESERVE_TIME_WINDOW = "RESERVE_TIME_WINDOW";
    public static final String VALIDATE_PLACEMENT = "VALIDATE_PLACEMENT";
    public static final String PROPOSE_REASSIGNMENT = "PROPOSE_REASSIGNMENT";
    public static final String PLAN_READY = "PLAN_READY";
    private MessageTypes() {}
}
