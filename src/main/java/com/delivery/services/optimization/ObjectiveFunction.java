package com.delivery.services.optimization;

import com.delivery.domain.model.DeliveryPlan;
import com.delivery.domain.model.Route;
import com.delivery.domain.model.Store;
import com.delivery.domain.model.TimeWindow;
import com.delivery.domain.model.Vehicle;
import com.delivery.dto.InitializationData;
import com.delivery.dto.ObjectiveScoreBreakdown;
import com.delivery.dto.OrderAssignmentResult;
import com.delivery.services.validation.ConstraintValidationService;
import com.delivery.services.validation.ValidationResult;

import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Целевая функция F = alpha*W + beta*L + gamma*G + delta*T + epsilon*R.
 */
public class ObjectiveFunction {

    public static final double DEFAULT_ALPHA = 1.0;
    public static final double DEFAULT_BETA = 1.0;
    public static final double DEFAULT_GAMMA = 100.0;
    public static final double DEFAULT_DELTA = 0.5;
    public static final double DEFAULT_EPSILON = 1.0;

    private static final double EARTH_RADIUS_KM = 6371.0;
    private static final LocalTime TARGET_DELIVERY_TIME = LocalTime.of(10, 30);

    private final ConstraintValidationService validationService =
            new ConstraintValidationService();

    public double calculate(
            double w, double l, double g, double t, double r,
            double alpha, double beta, double gamma, double delta, double epsilon
    ) {
        return alpha * w + beta * l + gamma * g + delta * t + epsilon * r;
    }

    public ObjectiveScoreBreakdown evaluate(DeliveryPlan plan, InitializationData data) {
        return evaluate(
                plan,
                data,
                DEFAULT_ALPHA,
                DEFAULT_BETA,
                DEFAULT_GAMMA,
                DEFAULT_DELTA,
                DEFAULT_EPSILON
        );
    }

    public ObjectiveScoreBreakdown evaluate(
            DeliveryPlan plan,
            InitializationData data,
            double alpha,
            double beta,
            double gamma,
            double delta,
            double epsilon
    ) {
        if (plan == null) {
            double g = 1000.0;
            double total = calculate(0.0, 0.0, g, 0.0, 0.0, alpha, beta, gamma, delta, epsilon);
            return new ObjectiveScoreBreakdown(0.0, 0.0, g, 0.0, 0.0, total);
        }

        Map<String, Store> storesById = indexStores(data);
        Map<String, Vehicle> vehiclesById = indexVehicles(data);
        Map<String, TimeWindow> windowsById = indexTimeWindows(data);

        List<Route> routes = plan.getRoutes() != null ? plan.getRoutes() : Collections.emptyList();

        double wCost = 0.0;
        double tDeviation = 0.0;
        double rUnusedCapacity = 0.0;
        List<Double> utilizationRatios = new ArrayList<>();

        for (Route route : routes) {
            Vehicle vehicle = route.getVehicleId() != null ? vehiclesById.get(route.getVehicleId()) : null;
            double costPerKm = (vehicle != null && vehicle.getCostPerKm() > 0) ? vehicle.getCostPerKm() : 1.0;
            double capacity = (vehicle != null && vehicle.getCapacity() > 0) ? vehicle.getCapacity() : 0.0;

            List<OrderAssignmentResult> stops = route.getAssignments() != null
                    ? route.getAssignments()
                    : Collections.emptyList();

            double routeDistanceKm = 0.0;
            double routeLoad = 0.0;
            Store prevStore = null;

            for (OrderAssignmentResult stop : stops) {
                routeLoad += stop.getQuantity();
                Store currentStore = stop.getStoreId() != null ? storesById.get(stop.getStoreId()) : null;

                if (prevStore != null && currentStore != null) {
                    routeDistanceKm += haversineKm(
                            prevStore.getLatitude(), prevStore.getLongitude(),
                            currentStore.getLatitude(), currentStore.getLongitude()
                    );
                } else if (currentStore != null) {
                    routeDistanceKm += 1.0;
                }
                prevStore = currentStore;

                TimeWindow tw = stop.getTimeWindowId() != null ? windowsById.get(stop.getTimeWindowId()) : null;
                tDeviation += calculateTimeDeviationHours(tw, stop.getWindowStart(), stop.getWindowEnd());
            }

            wCost += routeDistanceKm * costPerKm;

            if (capacity > 0.0) {
                double ratio = routeLoad / capacity;
                utilizationRatios.add(ratio);
                rUnusedCapacity += Math.max(0.0, 1.0 - ratio);
            }
        }

        // Штраф за неразмещённые заказы
        int unassignedCount = plan.getUnassignedOrders() != null ? plan.getUnassignedOrders().size() : 0;
        wCost += unassignedCount * 50.0;

        // Неравномерность загрузки между маршрутами (стандартное отклонение коэффициента загрузки)
        double lImbalance = calculateStdDev(utilizationRatios);

        // Нарушения жёстких ограничений
        ValidationResult validation = validationService.validatePlan(plan, data);
        double gViolations = validation.isValid() ? 0.0 : validation.getViolations().size();

        double total = calculate(
                wCost,
                lImbalance,
                gViolations,
                tDeviation,
                rUnusedCapacity,
                alpha,
                beta,
                gamma,
                delta,
                epsilon
        );

        return new ObjectiveScoreBreakdown(
                wCost,
                lImbalance,
                gViolations,
                tDeviation,
                rUnusedCapacity,
                total
        );
    }

    private double calculateTimeDeviationHours(TimeWindow tw, String startStr, String endStr) {
        String s = startStr != null ? startStr : (tw != null ? tw.getStart() : null);
        String e = endStr != null ? endStr : (tw != null ? tw.getEnd() : null);
        if (s == null || e == null) {
            return 0.0;
        }
        try {
            LocalTime start = LocalTime.parse(s.trim());
            LocalTime end = LocalTime.parse(e.trim());
            long midMinutes = Duration.between(LocalTime.MIDNIGHT, start).toMinutes()
                    + Duration.between(start, end).toMinutes() / 2;
            LocalTime midpoint = LocalTime.MIDNIGHT.plusMinutes(midMinutes);
            long diffMinutes = Math.abs(Duration.between(TARGET_DELIVERY_TIME, midpoint).toMinutes());
            return diffMinutes / 60.0;
        } catch (DateTimeParseException ex) {
            return 1.0;
        }
    }

    private double calculateStdDev(List<Double> values) {
        if (values.size() <= 1) {
            return 0.0;
        }
        double sum = 0.0;
        for (double v : values) {
            sum += v;
        }
        double mean = sum / values.size();
        double sqDiffSum = 0.0;
        for (double v : values) {
            double diff = v - mean;
            sqDiffSum += diff * diff;
        }
        return Math.sqrt(sqDiffSum / values.size());
    }

    private double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }

    private Map<String, Store> indexStores(InitializationData data) {
        Map<String, Store> map = new HashMap<>();
        if (data != null && data.getStores() != null) {
            for (Store s : data.getStores()) {
                if (s != null && s.getId() != null) {
                    map.put(s.getId(), s);
                }
            }
        }
        return map;
    }

    private Map<String, Vehicle> indexVehicles(InitializationData data) {
        Map<String, Vehicle> map = new HashMap<>();
        if (data != null && data.getVehicles() != null) {
            for (Vehicle v : data.getVehicles()) {
                if (v != null && v.getId() != null) {
                    map.put(v.getId(), v);
                }
            }
        }
        return map;
    }

    private Map<String, TimeWindow> indexTimeWindows(InitializationData data) {
        Map<String, TimeWindow> map = new HashMap<>();
        if (data != null && data.getTimeWindows() != null) {
            for (TimeWindow tw : data.getTimeWindows()) {
                if (tw != null && tw.getId() != null) {
                    map.put(tw.getId(), tw);
                }
            }
        }
        return map;
    }
}