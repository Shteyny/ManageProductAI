package com.delivery.dto;

public class StoreConstraintCheckResponse {
    private String orderId;
    private String storeId;
    private boolean allowed;
    private String reason;

    public StoreConstraintCheckResponse() {
    }

    public StoreConstraintCheckResponse(String orderId, String storeId, boolean allowed, String reason) {
        this.orderId = orderId;
        this.storeId = storeId;
        this.allowed = allowed;
        this.reason = reason;
    }

    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public String getStoreId() { return storeId; }
    public void setStoreId(String storeId) { this.storeId = storeId; }
    public boolean isAllowed() { return allowed; }
    public void setAllowed(boolean allowed) { this.allowed = allowed; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
}