package com.delivery.communication;

/**
 * Имена протоколов / типов сообщений прикладного ACL-уровня.
 */
public final class MessageTypes {

    // Этап 4: регистрация и готовность
    public static final String REGISTER_AGENT = "REGISTER_AGENT";
    public static final String AGENT_READY = "AGENT_READY";
    public static final String AGENT_NOT_READY = "AGENT_NOT_READY";

    // Динамическое добавление сущностей с клиентов (GUI / сетевой режим)
    public static final String ADD_ORDER = "ADD_ORDER";
    public static final String ADD_VEHICLE = "ADD_VEHICLE";

    // Этап 5: формирование расписания
    public static final String START_SCHEDULING = "START_SCHEDULING";
    public static final String FIND_VEHICLE = "FIND_VEHICLE";
    public static final String RESERVE_VEHICLE = "RESERVE_VEHICLE";
    public static final String RELEASE_VEHICLE = "RELEASE_VEHICLE";
    public static final String RESERVE_TIME_WINDOW = "RESERVE_TIME_WINDOW";
    public static final String RELEASE_TIME_WINDOW = "RELEASE_TIME_WINDOW";
    public static final String CHECK_STORE_CONSTRAINTS = "CHECK_STORE_CONSTRAINTS";
    public static final String ORDER_ASSIGNMENT_RESULT = "ORDER_ASSIGNMENT_RESULT";
    public static final String PLAN_READY = "PLAN_READY";

    // Этапы 6-7: проверка ограничений и оптимизация
    public static final String VALIDATE_PLACEMENT = "VALIDATE_PLACEMENT";
    public static final String OPTIMIZE_PLAN = "OPTIMIZE_PLAN";
    public static final String PROPOSE_REASSIGNMENT = "PROPOSE_REASSIGNMENT";

    private MessageTypes() {
    }
}
