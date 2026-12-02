package com.delivery.dto;

public class TimeWindowReservationResponse {
    private String orderId;
    private String timeWindowId;
    private String storeId;
    private String start;
    private String end;
    private boolean reserved;
    private String reason;

    public TimeWindowReservationResponse() {
    }

    public TimeWindowReservationResponse(
            String orderId,
            String timeWindowId,
            String storeId,
            String start,
            String end,
            boolean reserved,
            String reason
    ) {
        this.orderId = orderId;
        this.timeWindowId = timeWindowId;
        this.storeId = storeId;
        this.start = start;
        this.end = end;
        this.reserved = reserved;
        this.reason = reason;
    }

    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public String getTimeWindowId() { return timeWindowId; }
    public void setTimeWindowId(String timeWindowId) { this.timeWindowId = timeWindowId; }
    public String getStoreId() { return storeId; }
    public void setStoreId(String storeId) { this.storeId = storeId; }
    public String getStart() { return start; }
    public void setStart(String start) { this.start = start; }
    public String getEnd() { return end; }
    public void setEnd(String end) { this.end = end; }
    public boolean isReserved() { return reserved; }
    public void setReserved(boolean reserved) { this.reserved = reserved; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
}