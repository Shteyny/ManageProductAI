package com.delivery.communication;

/** Имена типов сообщений прикладного протокола. */
public final class MessageTypes {
    public static final String PROTOCOL = "delivery-v1";
    public static final String READY_REQUEST = "READY_REQUEST";
    public static final String AGENT_READY = "AGENT_READY";
    public static final String PING = "PING";
    public static final String PONG = "PONG";
    public static final String ERROR = "ERROR";
    public static final String RESET_ORDER = "RESET_ORDER";
    public static final String APPLY_ORDER_RESULT = "APPLY_ORDER_RESULT";
    public static final String OPTIMIZE_PLAN = "OPTIMIZE_PLAN";
    public static final String OPTIMIZATION_RESULT = "OPTIMIZATION_RESULT";
    public static final String GET_ORDER = "GET_ORDER";
    public static final String SCHEDULE_ORDER = "SCHEDULE_ORDER";
    public static final String ORDER_RESULT = "ORDER_RESULT";
    public static final String FIND_TIME_WINDOW = "FIND_TIME_WINDOW";
    public static final String FIND_STORE = "FIND_STORE";
    public static final String RESERVE_VEHICLE = "RESERVE_VEHICLE";
    public static final String CONFIRM_RESERVATION = "CONFIRM_RESERVATION";
    public static final String RELEASE_RESERVATION = "RELEASE_RESERVATION";
    public static final String REGISTER_AGENT = "REGISTER_AGENT";
    public static final String FIND_VEHICLE = "FIND_VEHICLE";
    public static final String RESERVE_TIME_WINDOW = "RESERVE_TIME_WINDOW";
    public static final String VALIDATE_PLACEMENT = "VALIDATE_PLACEMENT";
    public static final String PROPOSE_REASSIGNMENT = "PROPOSE_REASSIGNMENT";
    public static final String PLAN_READY = "PLAN_READY";
    private MessageTypes() {}
}
