package com.delivery.domain.model;

/** Модель предметной области Route. */
public class Route {
    private String id;
    private String vehicleId;

    public Route() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getVehicleId() { return vehicleId; }
    public void setVehicleId(String vehicleId) { this.vehicleId = vehicleId; }
}
