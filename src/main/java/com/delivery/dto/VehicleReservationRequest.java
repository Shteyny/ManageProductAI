package com.delivery.dto;

public class VehicleReservationRequest {
    private String orderId;
    private double quantity;

    public VehicleReservationRequest() {
    }

    public VehicleReservationRequest(String orderId, double quantity) {
        this.orderId = orderId;
        this.quantity = quantity;
    }

    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public double getQuantity() { return quantity; }
    public void setQuantity(double quantity) { this.quantity = quantity; }
}