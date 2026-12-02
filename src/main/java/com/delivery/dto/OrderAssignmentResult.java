package com.delivery.dto;

import com.delivery.domain.enums.OrderStatus;

public class OrderAssignmentResult {
    private String orderId;
    private String storeId;
    private double quantity;
    private int priority;
    private OrderStatus status;
    private String vehicleId;
    private String timeWindowId;
    private String windowStart;
    private String windowEnd;
    private String reason;

    public OrderAssignmentResult() {
    }

    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public String getStoreId() { return storeId; }
    public void setStoreId(String storeId) { this.storeId = storeId; }
    public double getQuantity() { return quantity; }
    public void setQuantity(double quantity) { this.quantity = quantity; }
    public int getPriority() { return priority; }
    public void setPriority(int priority) { this.priority = priority; }
    public OrderStatus getStatus() { return status; }
    public void setStatus(OrderStatus status) { this.status = status; }
    public String getVehicleId() { return vehicleId; }
    public void setVehicleId(String vehicleId) { this.vehicleId = vehicleId; }
    public String getTimeWindowId() { return timeWindowId; }
    public void setTimeWindowId(String timeWindowId) { this.timeWindowId = timeWindowId; }
    public String getWindowStart() { return windowStart; }
    public void setWindowStart(String windowStart) { this.windowStart = windowStart; }
    public String getWindowEnd() { return windowEnd; }
    public void setWindowEnd(String windowEnd) { this.windowEnd = windowEnd; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
}