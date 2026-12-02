package com.delivery.dto;

public class TimeWindowReservationRequest {
    private String orderId;
    private String storeId;

    public TimeWindowReservationRequest() {
    }

    public TimeWindowReservationRequest(String orderId, String storeId) {
        this.orderId = orderId;
        this.storeId = storeId;
    }

    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public String getStoreId() { return storeId; }
    public void setStoreId(String storeId) { this.storeId = storeId; }
}