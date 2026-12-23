package com.delivery.services.validation;

import com.delivery.domain.model.DeliveryPlan;
import com.delivery.domain.model.Order;
import com.delivery.domain.model.Route;
import com.delivery.domain.model.Store;
import com.delivery.domain.model.TimeWindow;
import com.delivery.domain.model.Vehicle;
import com.delivery.dto.InitializationData;
import com.delivery.dto.OrderAssignmentResult;

import com.delivery.services.scheduling.VehicleCalendar;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Проверка жёстких ограничений плана доставки (Этап 6).
 */
public class ConstraintValidationService {

    /**
     * Базовая проверка без параметров для обратной совместимости.
     */
    public boolean validate() {
        return true;
    }

    /**
     * Проверяет план доставки на соответствие жёстким ограничениям предметной области.
     */
    public ValidationResult validatePlan(DeliveryPlan plan, InitializationData data) {
        List<ConstraintViolation> violations = new ArrayList<>();

        if (plan == null) {
            violations.add(new ConstraintViolation(
                    "NULL_PLAN",
                    "План доставки отсутствует (null)",
                    null, null, null, null
            ));
            return ValidationResult.invalid(violations);
        }

        Map<String, Store> storesById = indexStores(data);
        Map<String, Order> ordersById = indexOrders(data);
        Map<String, Vehicle> vehiclesById = indexVehicles(data);
        Map<String, TimeWindow> windowsById = indexTimeWindows(data);

        Set<String> seenOrderIds = new HashSet<>();
        Map<String, VehicleCalendar> calendars = new HashMap<>();
        Set<String> reservedWindowIds = new HashSet<>();

        List<Route> routes = plan.getRoutes() != null ? plan.getRoutes() : Collections.emptyList();
        for (Route route : routes) {
            String vehicleId = route.getVehicleId();
            Vehicle vehicle = vehicleId != null ? vehiclesById.get(vehicleId) : null;

            if (vehicle == null) {
                violations.add(new ConstraintViolation(
                        "UNKNOWN_VEHICLE",
                        "Маршрут ссылается на несуществующий автомобиль",
                        null, vehicleId, null, null
                ));
            } else if (!Boolean.TRUE.equals(vehicle.getAvailable())) {
                violations.add(new ConstraintViolation(
                        "VEHICLE_UNAVAILABLE",
                        "Автомобиль назначен в маршрут при available=false",
                        null, vehicleId, null, null
                ));
            }

            List<OrderAssignmentResult> assignments = route.getAssignments() != null
                    ? route.getAssignments()
                    : Collections.emptyList();

            double calculatedLoad = 0.0;
            double volume = 0;

            for (OrderAssignmentResult assignment : assignments) {
                String orderId = assignment.getOrderId();
                if (orderId != null && !seenOrderIds.add(orderId)) {
                    violations.add(new ConstraintViolation(
                            "DUPLICATE_ORDER_ASSIGNMENT",
                            "Заказ назначен более одного раза в плане",
                            orderId, vehicleId, assignment.getTimeWindowId(), assignment.getStoreId()
                    ));
                }

                Order order = orderId != null ? ordersById.get(orderId) : null;
                double qty = assignment.getQuantity() > 0
                        ? assignment.getQuantity()
                        : (order != null ? order.getQuantity() : 0.0);

                if (qty <= 0) {
                    violations.add(new ConstraintViolation(
                            "INVALID_QUANTITY",
                            "Некорректный объём заказа (должен быть > 0)",
                            orderId, vehicleId, assignment.getTimeWindowId(), assignment.getStoreId()
                    ));
                }

                calculatedLoad += qty;
                if (order != null && vehicle != null) {
                    volume += order.volume;
                    if (!vehicle.supports(order) || volume > vehicle.volume) {
                        violations.add(new ConstraintViolation("VEHICLE_REQUIREMENTS",
                                "Не подходит категория, расположение или объём кузова",
                                orderId, vehicleId, assignment.getTimeWindowId(), assignment.getStoreId()));
                    }
                }

                String storeId = assignment.getStoreId() != null
                        ? assignment.getStoreId()
                        : (order != null ? order.getStoreId() : null);

                if (storeId == null || !storesById.containsKey(storeId)) {
                    violations.add(new ConstraintViolation(
                            "UNKNOWN_STORE",
                            "Магазин не найден в исходных данных",
                            orderId, vehicleId, assignment.getTimeWindowId(), storeId
                    ));
                } else if (order != null && order.getStoreId() != null
                        && !order.getStoreId().equals(storeId)) {
                    violations.add(new ConstraintViolation(
                            "STORE_MISMATCH",
                            "Магазин назначения не совпадает с магазином заказа (" + order.getStoreId() + ")",
                            orderId, vehicleId, assignment.getTimeWindowId(), storeId
                    ));
                }

                String windowId = assignment.getTimeWindowId();
                if (windowId == null || windowId.isBlank()) {
                    violations.add(new ConstraintViolation(
                            "MISSING_TIME_WINDOW",
                            "Не указано временное окно для назначенного заказа",
                            orderId, vehicleId, null, storeId
                    ));
                } else {
                    if (!reservedWindowIds.add(windowId)) {
                        violations.add(new ConstraintViolation(
                                "TIME_WINDOW_CONFLICT",
                                "Конфликт использования временного окна несколькими заказами",
                                orderId, vehicleId, windowId, storeId
                        ));
                    }

                    TimeWindow tw = windowsById.get(windowId);
                    if (tw == null) {
                        violations.add(new ConstraintViolation(
                                "UNKNOWN_TIME_WINDOW",
                                "Временное окно не найдено в исходных данных",
                                orderId, vehicleId, windowId, storeId
                        ));
                    } else {
                        if (vehicle != null && isValidInterval(tw.getStart(), tw.getEnd())) {
                            var calendar = calendars.computeIfAbsent(vehicleId, id -> new VehicleCalendar());
                            if (!calendar.reserve(LocalTime.parse(tw.getStart().trim()), LocalTime.parse(tw.getEnd().trim()))) {
                                violations.add(new ConstraintViolation("VEHICLE_WINDOW_OVERLAP",
                                        "Пересечение временных окон автомобиля " + vehicleId,
                                        orderId, vehicleId, windowId, storeId));
                            }
                            if (vehicle.pickupMinutes > com.delivery.services.scheduling.FleetPlanner.pickupBudget(tw)) {
                                violations.add(new ConstraintViolation("PICKUP_TOO_LATE", "Подача автомобиля позже окна",
                                        orderId, vehicleId, windowId, storeId));
                            }
                        }
                        if (tw.getStoreId() != null && storeId != null
                                && !tw.getStoreId().equals(storeId)) {
                            violations.add(new ConstraintViolation(
                                    "WINDOW_STORE_MISMATCH",
                                    "Временное окно принадлежит другому магазину (" + tw.getStoreId() + ")",
                                    orderId, vehicleId, windowId, storeId
                            ));
                        }

                        if (!isValidInterval(tw.getStart(), tw.getEnd())) {
                            violations.add(new ConstraintViolation(
                                    "INVALID_TIME_WINDOW_INTERVAL",
                                    "Некорректный интервал временного окна (" + tw.getStart() + " - " + tw.getEnd() + ")",
                                    orderId, vehicleId, windowId, storeId
                            ));
                        }
                    }
                }
            }

            if (vehicle != null && calculatedLoad > vehicle.getCapacity()) {
                violations.add(new ConstraintViolation(
                        "VEHICLE_CAPACITY_EXCEEDED",
                        "Превышена вместимость автомобиля (нагрузка=" + calculatedLoad
                                + ", вместимость=" + vehicle.getCapacity() + ")",
                        null, vehicleId, null, null
                ));
            }
        }

        List<OrderAssignmentResult> unassigned = plan.getUnassignedOrders() != null
                ? plan.getUnassignedOrders()
                : Collections.emptyList();

        for (OrderAssignmentResult item : unassigned) {
            if (item.getOrderId() != null && !seenOrderIds.add(item.getOrderId())) {
                violations.add(new ConstraintViolation(
                        "DUPLICATE_ORDER_ENTRY",
                        "Заказ присутствует одновременно в назначенных и неразмещённых",
                        item.getOrderId(), item.getVehicleId(), item.getTimeWindowId(), item.getStoreId()
                ));
            }
        }

        if (data != null && data.getOrders() != null) {
            for (Order order : data.getOrders()) {
                if (order.getId() != null && !seenOrderIds.contains(order.getId())) {
                    violations.add(new ConstraintViolation(
                            "UNACCOUNTED_ORDER",
                            "Заказ из исходных данных отсутствует в плане",
                            order.getId(), null, null, order.getStoreId()
                    ));
                }
            }
        }

        return violations.isEmpty()
                ? ValidationResult.ok()
                : ValidationResult.invalid(violations);
    }

    private boolean isValidInterval(String start, String end) {
        if (start == null || end == null) {
            return false;
        }
        try {
            LocalTime startTime = LocalTime.parse(start.trim());
            LocalTime endTime = LocalTime.parse(end.trim());
            return startTime.isBefore(endTime);
        } catch (DateTimeParseException ex) {
            return false;
        }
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

    private Map<String, Order> indexOrders(InitializationData data) {
        Map<String, Order> map = new HashMap<>();
        if (data != null && data.getOrders() != null) {
            for (Order o : data.getOrders()) {
                if (o != null && o.getId() != null) {
                    map.put(o.getId(), o);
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
