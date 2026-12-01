package com.delivery.services.validation;

import com.delivery.domain.enums.OrderStatus;
import com.delivery.domain.model.*;
import com.delivery.dto.InitializationData;
import com.delivery.dto.scheduling.OrderPlanningResult;
import com.delivery.dto.scheduling.PlanningOptions;
import com.delivery.dto.scheduling.TimeSlot;
import com.delivery.dto.validation.*;
import com.delivery.services.scheduling.PlacementRules;

import java.util.*;
import java.util.function.Function;
import static com.delivery.dto.validation.ConstraintCode.*;

/** Независимая проверка готового плана по исходным данным, без обращения к броням агентов. */
public class ConstraintValidationService {
    public ValidationReport validate(DeliveryPlan plan, InitializationData data, PlanningOptions options) {
        if (plan == null || data == null || options == null) {
            return new ValidationReport(List.of(new ConstraintViolation(INVALID_INPUT, null, null,
                    "Для проверки нужны план, исходные данные и параметры разгрузки.")));
        }
        return new Check(plan, data, options).run();
    }

    private static final class Check {
        private final DeliveryPlan plan;
        private final PlanningOptions options;
        private final List<ConstraintViolation> violations = new ArrayList<>();
        private final Map<String, Order> orders;
        private final Map<String, Vehicle> vehicles;
        private final Map<String, Store> stores;
        private final Map<String, TimeWindow> windows;
        private final Map<String, TimeSlot> windowBounds = new HashMap<>();
        private final Map<String, DeliveryAssignment> assigned = new LinkedHashMap<>();
        private final List<DeliveryAssignment> assignments = new ArrayList<>();

        private Check(DeliveryPlan plan, InitializationData data, PlanningOptions options) {
            this.plan = plan;
            this.options = options;
            orders = index(data.getOrders(), Order::getId, "заказ");
            vehicles = index(data.getVehicles(), Vehicle::getId, "автомобиль");
            stores = index(data.getStores(), Store::getId, "магазин");
            windows = index(data.getTimeWindows(), TimeWindow::getId, "временное окно");
            windows.forEach((id, window) -> {
                try {
                    windowBounds.put(id, new TimeSlot(PlacementRules.minute(window.getStart()), PlacementRules.minute(window.getEnd())));
                } catch (RuntimeException exception) {
                    add(INVALID_INPUT, null, id, "Некорректные границы исходного временного окна.");
                }
            });
        }

        private ValidationReport run() {
            checkResults();
            checkResources();
            checkRoutes();
            long count = plan.getResults().stream().filter(r -> r.status() == OrderStatus.ASSIGNED).count();
            String expectedStatus = count == plan.getResults().size() ? "DRAFT" : count == 0 ? "UNPLACED" : "PARTIAL";
            if (!expectedStatus.equals(plan.getStatus())) {
                add(PLAN_STATUS_MISMATCH, null, plan.getId(), "Статус плана не соответствует результатам заказов; ожидается " + expectedStatus + ".");
            }
            return new ValidationReport(violations);
        }

        private void checkResults() {
            Set<String> seen = new HashSet<>();
            Set<String> reservations = new HashSet<>();
            for (OrderPlanningResult result : plan.getResults()) {
                String id = result.orderId();
                if (!seen.add(id)) add(DUPLICATE_ORDER_RESULT, id, null, "Заказ представлен в результатах несколько раз.");
                Order order = orders.get(id);
                if (order == null) add(UNKNOWN_ORDER, id, null, "Заказ отсутствует в исходных данных.");
                if (result.status() != OrderStatus.ASSIGNED) continue;
                DeliveryAssignment assignment = result.assignment();
                assigned.putIfAbsent(id, assignment);
                assignments.add(assignment);
                if (!reservations.add(assignment.reservationId())) {
                    add(DUPLICATE_RESERVATION, id, assignment.reservationId(), "Один ключ брони использован для нескольких назначений.");
                }
                if (order != null) {
                    if (order.getQuantity() != assignment.quantity()) add(QUANTITY_MISMATCH, id, null, "Количество в назначении отличается от исходного заказа.");
                    if (!Objects.equals(order.getStoreId(), assignment.storeId())) add(STORE_MISMATCH, id, assignment.storeId(), "Магазин назначения отличается от магазина заказа.");
                }
                if (!stores.containsKey(assignment.storeId())) add(UNKNOWN_STORE, id, assignment.storeId(), "Магазин отсутствует в исходных данных.");
                Vehicle vehicle = vehicles.get(assignment.vehicleId());
                if (vehicle == null) add(UNKNOWN_VEHICLE, id, assignment.vehicleId(), "Автомобиль отсутствует в исходных данных.");
                else if (!vehicle.getAvailable()) add(VEHICLE_UNAVAILABLE, id, assignment.vehicleId(), "Автомобиль недоступен.");
                TimeWindow window = windows.get(assignment.timeWindowId());
                if (window == null) add(UNKNOWN_TIME_WINDOW, id, assignment.timeWindowId(), "Временное окно отсутствует в исходных данных.");
                else {
                    if (!Objects.equals(window.getStoreId(), assignment.storeId())) add(WINDOW_MISMATCH, id, window.getId(), "Временное окно принадлежит другому магазину.");
                    TimeSlot bounds = windowBounds.get(window.getId());
                    if (bounds != null && (assignment.startMinute() < bounds.startMinute() || assignment.endMinute() > bounds.endMinute())) {
                        add(WINDOW_BOUNDS, id, window.getId(), "Интервал разгрузки выходит за границы временного окна.");
                    }
                }
                if (assignment.endMinute() - assignment.startMinute() != options.serviceMinutes()) {
                    add(DURATION_MISMATCH, id, assignment.timeWindowId(), "Длительность разгрузки отличается от параметров планирования.");
                }
            }
            for (String id : orders.keySet()) {
                if (!seen.contains(id)) add(MISSING_ORDER_RESULT, id, null, "Отсутствует результат обработки исходного заказа.");
            }
        }

        private void checkResources() {
            Map<String, List<DeliveryAssignment>> byVehicle = group(DeliveryAssignment::vehicleId);
            byVehicle.forEach((id, stops) -> {
                Vehicle vehicle = vehicles.get(id);
                if (vehicle != null) {
                    if (!Double.isFinite(vehicle.getCapacity()) || vehicle.getCapacity() < 0) {
                        add(INVALID_INPUT, null, id, "Некорректная вместимость исходного автомобиля.");
                    } else {
                        double load = stops.stream().mapToDouble(DeliveryAssignment::quantity).sum();
                        if (load > vehicle.getCapacity()) for (DeliveryAssignment stop : stops) {
                            add(CAPACITY_EXCEEDED, stop.orderId(), id, "Суммарный груз рейса " + load + " превышает вместимость " + vehicle.getCapacity() + ".");
                        }
                    }
                }
                try {
                    if (!new com.delivery.services.travel.TravelTimeService().feasible(stops, stores, options.averageSpeedKmh())) {
                        for (var stop : stops) add(TRAVEL_TIME, stop.orderId(), id, "Недостаточно времени на перемещение между магазинами по координатам.");
                    }
                } catch (IllegalArgumentException exception) { add(INVALID_INPUT, null, id, exception.getMessage()); }
                checkOverlaps(id, stops, VEHICLE_OVERLAP, "Разгрузки одного автомобиля пересекаются.");
            });
            group(DeliveryAssignment::timeWindowId).forEach((id, stops) ->
                    checkOverlaps(id, stops, WINDOW_OVERLAP, "Несколько доставок одновременно занимают одно временное окно."));
        }

        private void checkOverlaps(String resourceId, List<DeliveryAssignment> stops, ConstraintCode code, String message) {
            stops.sort(Comparator.comparingInt(DeliveryAssignment::startMinute));
            for (int i = 0; i < stops.size(); i++) {
                for (int j = i + 1; j < stops.size() && stops.get(j).startMinute() < stops.get(i).endMinute(); j++) {
                    add(code, stops.get(i).orderId(), resourceId, message);
                    add(code, stops.get(j).orderId(), resourceId, message);
                }
            }
        }

        private Map<String, List<DeliveryAssignment>> group(Function<DeliveryAssignment, String> key) {
            Map<String, List<DeliveryAssignment>> groups = new LinkedHashMap<>();
            for (DeliveryAssignment assignment : assignments) groups.computeIfAbsent(key.apply(assignment), ignored -> new ArrayList<>()).add(assignment);
            return groups;
        }

        private void checkRoutes() {
            Map<String, Integer> occurrences = new HashMap<>();
            Set<String> routeIds = new HashSet<>();
            Set<String> routedVehicles = new HashSet<>();
            for (Route route : plan.getRoutes()) {
                if (route.getId() == null || route.getId().isBlank() || !routeIds.add(route.getId())
                        || !routedVehicles.add(route.getVehicleId()) || !vehicles.containsKey(route.getVehicleId())
                        || route.getStops().isEmpty()) {
                    add(INVALID_ROUTE, null, route.getVehicleId(), "Некорректный ID маршрута, повторный автомобиль или пустой маршрут.");
                }
                DeliveryAssignment previous = null;
                for (int i = 0; i < route.getStops().size(); i++) {
                    RouteStop stop = route.getStops().get(i);
                    DeliveryAssignment assignment = stop.assignment();
                    if (assignment == null) {
                        add(INVALID_ROUTE, null, route.getVehicleId(), "Остановка не содержит назначения.");
                        continue;
                    }
                    String id = assignment.orderId();
                    occurrences.merge(id, 1, Integer::sum);
                    if (stop.sequence() != i + 1 || (previous != null && previous.endMinute() > assignment.startMinute())) {
                        add(INVALID_ROUTE, id, route.getVehicleId(), "Нарушена нумерация или хронология остановок.");
                    }
                    if (!Objects.equals(route.getVehicleId(), assignment.vehicleId()) || !assignment.equals(assigned.get(id))) {
                        add(ROUTE_MISMATCH, id, route.getVehicleId(), "Остановка не совпадает с назначением заказа или автомобилем маршрута.");
                    }
                    previous = assignment;
                }
            }
            assigned.forEach((id, assignment) -> {
                int count = occurrences.getOrDefault(id, 0);
                if (count == 0) add(MISSING_ROUTE_STOP, id, assignment.vehicleId(), "Назначенный заказ отсутствует в маршрутах.");
                if (count > 1) add(DUPLICATE_ROUTE_STOP, id, assignment.vehicleId(), "Заказ включён в маршруты несколько раз.");
            });
        }

        private <T> Map<String, T> index(List<T> items, Function<T, String> idGetter, String type) {
            Map<String, T> result = new LinkedHashMap<>();
            if (items == null) return result;
            for (T item : items) {
                String id = item == null ? null : idGetter.apply(item);
                if (id == null || id.isBlank() || result.putIfAbsent(id, item) != null) {
                    add(INVALID_INPUT, null, id, "Пустой или повторяющийся объект исходных данных: " + type + ".");
                }
            }
            return result;
        }

        private void add(ConstraintCode code, String orderId, String resourceId, String message) {
            ConstraintViolation violation = new ConstraintViolation(code, orderId, resourceId, message);
            if (!violations.contains(violation)) violations.add(violation);
        }
    }
}
