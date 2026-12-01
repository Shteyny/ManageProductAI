package com.delivery.domain.model;

import java.util.List;

/** Один рейс автомобиля с остановками в хронологическом порядке. */
public class Route {
    private String id;
    private String vehicleId;
    private List<RouteStop> stops = List.of();

    public Route() {}
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getVehicleId() { return vehicleId; }
    public void setVehicleId(String vehicleId) { this.vehicleId = vehicleId; }
    public List<RouteStop> getStops() { return stops; }
    public void setStops(List<RouteStop> stops) { this.stops = List.copyOf(stops); }
}
