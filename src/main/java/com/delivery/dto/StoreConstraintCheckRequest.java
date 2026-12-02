package com.delivery.dto;

public class StoreConstraintCheckRequest {
    private String orderId;
    private String storeId;
    private double quantity;
    private String timeWindowId;

    public StoreConstraintCheckRequest() {
    }

    public StoreConstraintCheckRequest(
            String orderId,
            String storeId,
            double quantity,
            String timeWindowId
    ) {
        this.orderId = orderId;
        this.storeId = storeId;
        this.quantity = quantity;
        this.timeWindowId = timeWindowId;
    }

    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public String getStoreId() { return storeId; }
    public void setStoreId(String storeId) { this.storeId = storeId; }
    public double getQuantity() { return quantity; }
    public void setQuantity(double quantity) { this.quantity = quantity; }
    public String getTimeWindowId() { return timeWindowId; }
    public void setTimeWindowId(String timeWindowId) { this.timeWindowId = timeWindowId; }
}