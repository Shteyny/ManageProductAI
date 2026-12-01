package com.delivery.services.travel;

import com.delivery.domain.model.*;
import java.util.*;

/** Приближение по большому кругу, радиус сферы 6371 км. Первый участок от склада не задан. */
public class TravelTimeService {
    public double distanceKm(String from, String to, Map<String, Store> stores) {
        if (Objects.equals(from, to)) return 0;
        Store a = stores.get(from), b = stores.get(to);
        if (a == null || b == null) throw new IllegalArgumentException("Нет координат магазина для расчёта перемещения.");
        for (Store store : List.of(a, b)) if (!Double.isFinite(store.getLatitude()) || !Double.isFinite(store.getLongitude())
                || Math.abs(store.getLatitude()) > 90 || Math.abs(store.getLongitude()) > 180)
            throw new IllegalArgumentException("Некорректные координаты магазина.");
        double lat = Math.toRadians(b.getLatitude() - a.getLatitude());
        double lon = Math.toRadians(b.getLongitude() - a.getLongitude());
        double h = Math.pow(Math.sin(lat / 2), 2) + Math.cos(Math.toRadians(a.getLatitude()))
                * Math.cos(Math.toRadians(b.getLatitude())) * Math.pow(Math.sin(lon / 2), 2);
        return 6371 * 2 * Math.asin(Math.sqrt(Math.max(0, Math.min(1, h))));
    }
    public int minutes(String from, String to, Map<String, Store> stores, double speedKmh) {
        if (!Double.isFinite(speedKmh) || speedKmh <= 0) throw new IllegalArgumentException("Средняя скорость должна быть положительным конечным числом.");
        double minutes = Math.ceil(distanceKm(from, to, stores) * 60 / speedKmh);
        return (int) Math.min(Integer.MAX_VALUE, minutes);
    }
    public boolean feasible(List<DeliveryAssignment> assignments, Map<String, Store> stores, double speed) {
        var sorted = assignments.stream().sorted(Comparator.comparingInt(DeliveryAssignment::startMinute)).toList();
        for (int i = 1; i < sorted.size(); i++) {
            var previous = sorted.get(i - 1); var next = sorted.get(i);
            if ((long) previous.endMinute() + minutes(previous.storeId(), next.storeId(), stores, speed) > next.startMinute()) return false;
        }
        return true;
    }
}
