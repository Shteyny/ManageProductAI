package com.delivery.services.validation;

/**
 * Описание выявленного нарушения жёсткого ограничения плана доставки.
 */
public class ConstraintViolation {

    private final String code;
    private final String message;
    private final String orderId;
    private final String vehicleId;
    private final String timeWindowId;
    private final String storeId;

    public ConstraintViolation(
            String code,
            String message,
            String orderId,
            String vehicleId,
            String timeWindowId,
            String storeId
    ) {
        this.code = code;
        this.message = message;
        this.orderId = orderId;
        this.vehicleId = vehicleId;
        this.timeWindowId = timeWindowId;
        this.storeId = storeId;
    }

    public String getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

    public String getOrderId() {
        return orderId;
    }

    public String getVehicleId() {
        return vehicleId;
    }

    public String getTimeWindowId() {
        return timeWindowId;
    }

    public String getStoreId() {
        return storeId;
    }

    @Override
    public String toString() {
        return "[" + code + "] " + message
                + (orderId != null ? " (order=" + orderId + ")" : "")
                + (vehicleId != null ? " (vehicle=" + vehicleId + ")" : "")
                + (timeWindowId != null ? " (window=" + timeWindowId + ")" : "")
                + (storeId != null ? " (store=" + storeId + ")" : "");
    }
}