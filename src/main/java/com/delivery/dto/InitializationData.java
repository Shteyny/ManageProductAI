package com.delivery.dto;

import com.delivery.domain.model.*;
import java.util.List;

/** Проверенные исходные данные для запуска системы. */
public class InitializationData {
    private List<Store> stores;
    private List<Order> orders;
    private List<Vehicle> vehicles;
    private List<TimeWindow> timeWindows;

    public List<Store> getStores() { return stores; }
    public void setStores(List<Store> stores) { this.stores = stores; }
    public List<Order> getOrders() { return orders; }
    public void setOrders(List<Order> orders) { this.orders = orders; }
    public List<Vehicle> getVehicles() { return vehicles; }
    public void setVehicles(List<Vehicle> vehicles) { this.vehicles = vehicles; }
    public List<TimeWindow> getTimeWindows() { return timeWindows; }
    public void setTimeWindows(List<TimeWindow> timeWindows) { this.timeWindows = timeWindows; }
}
