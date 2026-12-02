package com.delivery.domain.model;

import com.delivery.dto.OrderAssignmentResult;
import java.util.ArrayList;
import java.util.List;

/** Модель маршрута автомобиля в плане доставки. */
public class Route {
    private String id;
    private String vehicleId;
    private double totalLoad;
    private List<OrderAssignmentResult> assignments = new ArrayList<>();

    public Route() {
    }

    public Route(String id, String vehicleId) {
        this.id = id;
        this.vehicleId = vehicleId;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getVehicleId() { return vehicleId; }
    public void setVehicleId(String vehicleId) { this.vehicleId = vehicleId; }

    public double getTotalLoad() { return totalLoad; }
    public void setTotalLoad(double totalLoad) { this.totalLoad = totalLoad; }

    public List<OrderAssignmentResult> getAssignments() { return assignments; }
    public void setAssignments(List<OrderAssignmentResult> assignments) {
        this.assignments = assignments != null ? assignments : new ArrayList<>();
    }

    public void addAssignment(OrderAssignmentResult assignment) {
        this.assignments.add(assignment);
        this.totalLoad += assignment.getQuantity();
    }
}