package com.delivery.domain.model;

/** Модель предметной области Vehicle. */
public class Vehicle {
    private String id;
    private double capacity;
    private double costPerKm;
    private boolean available;

    public double volume;
    public int pickupMinutes;
    public String category;
    public String location;
    public com.delivery.communication.rental.RentalOffer rental;

    public boolean supports(Order order) {
        return (order.category == null || order.category.equals(category))
                && (order.location == null || order.location.equals(location));
    }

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
