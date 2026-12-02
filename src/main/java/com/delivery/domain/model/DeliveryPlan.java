package com.delivery.domain.model;

import com.delivery.dto.OrderAssignmentResult;
import java.util.ArrayList;
import java.util.List;

/** Модель чернового/итогового плана доставки. */
public class DeliveryPlan {
    private String id;
    private String status;
    private List<Route> routes = new ArrayList<>();
    private List<OrderAssignmentResult> unassignedOrders = new ArrayList<>();

    public DeliveryPlan() {
    }

    public DeliveryPlan(String id, String status) {
        this.id = id;
        this.status = status;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public List<Route> getRoutes() { return routes; }
    public void setRoutes(List<Route> routes) {
        this.routes = routes != null ? routes : new ArrayList<>();
    }

    public List<OrderAssignmentResult> getUnassignedOrders() { return unassignedOrders; }
    public void setUnassignedOrders(List<OrderAssignmentResult> unassignedOrders) {
        this.unassignedOrders = unassignedOrders != null ? unassignedOrders : new ArrayList<>();
    }

    public void addRoute(Route route) {
        this.routes.add(route);
    }

    public void addUnassignedOrder(OrderAssignmentResult result) {
        this.unassignedOrders.add(result);
    }
}