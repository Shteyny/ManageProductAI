package com.delivery.dto;

public class VehicleReservationResponse {
    private String orderId;
    private String vehicleId;
    private boolean reserved;
    private double remainingCapacity;
    private String reason;

    public VehicleReservationResponse() {
    }

    public VehicleReservationResponse(
            String orderId,
            String vehicleId,
            boolean reserved,
            double remainingCapacity,
            String reason
    ) {
        this.orderId = orderId;
        this.vehicleId = vehicleId;
        this.reserved = reserved;
        this.remainingCapacity = remainingCapacity;
        this.reason = reason;
    }

    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public String getVehicleId() { return vehicleId; }
    public void setVehicleId(String vehicleId) { this.vehicleId = vehicleId; }
    public boolean isReserved() { return reserved; }
    public void setReserved(boolean reserved) { this.reserved = reserved; }
    public double getRemainingCapacity() { return remainingCapacity; }
    public void setRemainingCapacity(double remainingCapacity) { this.remainingCapacity = remainingCapacity; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
}