package com.delivery.domain.model;

import com.delivery.dto.scheduling.OrderPlanningResult;
import java.util.List;

/** Черновой план с маршрутами и результатом обработки каждого заказа. */
public class DeliveryPlan {
    private String id;
    private String status;
    private List<Route> routes = List.of();
    private List<OrderPlanningResult> results = List.of();

    public DeliveryPlan() {}
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public List<Route> getRoutes() { return routes; }
    public void setRoutes(List<Route> routes) { this.routes = List.copyOf(routes); }
    public List<OrderPlanningResult> getResults() { return results; }
    public void setResults(List<OrderPlanningResult> results) { this.results = List.copyOf(results); }
}
