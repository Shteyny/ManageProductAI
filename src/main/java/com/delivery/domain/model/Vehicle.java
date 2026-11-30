package com.delivery.domain.model;

/** Модель предметной области Vehicle. */
public class Vehicle {
    private String id;
    private double capacity;
    private double costPerKm;
    private boolean available;

    public Vehicle() {}

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public double getCapacity() { return capacity; }
    public void setCapacity(double capacity) { this.capacity = capacity; }
    public double getCostPerKm() { return costPerKm; }
    public void setCostPerKm(double costPerKm) { this.costPerKm = costPerKm; }
    public boolean getAvailable() { return available; }
    public void setAvailable(boolean available) { this.available = available; }
}
