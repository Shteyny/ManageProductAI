package com.delivery.services.validation;

import com.delivery.domain.model.*;
import com.delivery.dto.InitializationData;
import com.delivery.dto.input.InputIssue;
import com.delivery.services.scheduling.PlacementRules;
import java.util.*;
import java.util.function.Function;

/** Входные ограничения до создания агентов; не подменяет проверку готового плана. */
public class InputValidationService {
    public List<InputIssue> validate(InitializationData data) {
        List<InputIssue> issues = new ArrayList<>();
        if (data == null) return List.of(new InputIssue("$", "REQUIRED", "Исходные данные отсутствуют."));
        var stores = index(data.getStores(), Store::getId, "stores", issues);
        index(data.getOrders(), Order::getId, "orders", issues);
        index(data.getVehicles(), Vehicle::getId, "vehicles", issues);
        index(data.getTimeWindows(), TimeWindow::getId, "timeWindows", issues);
        each(data.getStores(), "stores", (store, path) -> {
            required(store.getName(), path + ".name", issues);
            required(store.getAddress(), path + ".address", issues);
            range(store.getLatitude(), -90, 90, path + ".latitude", issues);
            range(store.getLongitude(), -180, 180, path + ".longitude", issues);
        });
        each(data.getOrders(), "orders", (order, path) -> {
            required(order.getProductId(), path + ".productId", issues);
            reference(order.getStoreId(), stores, path + ".storeId", issues);
            if (order.getQuantity() <= 0) add(issues, path + ".quantity", "RANGE", "Количество должно быть положительным целым числом.");
            if (order.getPriority() < 0) add(issues, path + ".priority", "RANGE", "Приоритет не должен быть отрицательным.");
        });
        each(data.getVehicles(), "vehicles", (vehicle, path) -> {
            if (!Double.isFinite(vehicle.getCapacity()) || vehicle.getCapacity() <= 0) add(issues, path + ".capacity", "RANGE", "Вместимость должна быть положительным конечным числом.");
            if (!Double.isFinite(vehicle.getCostPerKm()) || vehicle.getCostPerKm() < 0) add(issues, path + ".costPerKm", "RANGE", "Стоимость за км должна быть конечной и неотрицательной.");
        });
        each(data.getTimeWindows(), "timeWindows", (window, path) -> {
            reference(window.getStoreId(), stores, path + ".storeId", issues);
            Integer start = minute(window.getStart(), path + ".start", false, issues);
            Integer end = minute(window.getEnd(), path + ".end", true, issues);
            if (start != null && end != null && start >= end) add(issues, path + ".end", "TIME_RANGE", "Конец окна должен быть позже начала в пределах одних суток.");
        });
        return List.copyOf(issues);
    }

    private <T> Map<String, T> index(List<T> values, Function<T, String> id, String path, List<InputIssue> issues) {
        Map<String, T> found = new HashMap<>(); Set<String> localNames = new HashSet<>();
        if (values == null) { add(issues, path, "REQUIRED_COLLECTION", "Коллекция отсутствует. Для пустого набора укажите []."); return found; }
        for (int i = 0; i < values.size(); i++) {
            T value = values.get(i); String location = path + "[" + i + "]";
            if (value == null) { add(issues, location, "REQUIRED", "Пустой объект недопустим."); continue; }
            String key = id.apply(value);
            if (!required(key, location + ".id", issues)) continue;
            if (!key.equals(key.trim())) add(issues, location + ".id", "ID_WHITESPACE", "ID не должен иметь пробелов по краям.");
            if (found.putIfAbsent(key, value) != null) add(issues, location + ".id", "DUPLICATE_ID", "ID повторяется внутри коллекции.");
            String localName = key.trim().replaceAll("[^a-zA-Z0-9_.-]", "_");
            if (!localNames.add(localName)) add(issues, location + ".id", "AGENT_NAME_COLLISION", "После подготовки имени JADE этот ID совпадает с другим ID.");
        }
        return found;
    }

    private void reference(String id, Map<String, ?> stores, String path, List<InputIssue> issues) {
        if (required(id, path, issues) && !stores.containsKey(id)) add(issues, path, "UNKNOWN_STORE", "Указанный магазин отсутствует в stores.");
    }
    private boolean required(String value, String path, List<InputIssue> issues) {
        if (value == null || value.isBlank()) { add(issues, path, "REQUIRED", "Обязательное текстовое поле не заполнено."); return false; }
        return true;
    }
    private void range(double value, double min, double max, String path, List<InputIssue> issues) {
        if (!Double.isFinite(value) || value < min || value > max) add(issues, path, "RANGE", "Значение должно быть конечным числом от " + min + " до " + max + ".");
    }
    private Integer minute(String value, String path, boolean end, List<InputIssue> issues) {
        if (value == null || !value.matches("\\d{2}:\\d{2}")) { add(issues, path, "TIME", "Ожидается время HH:mm."); return null; }
        try {
            int minute = PlacementRules.minute(value);
            if (minute == 1440 && !end) throw new IllegalArgumentException();
            return minute;
        } catch (RuntimeException exception) { add(issues, path, "TIME", "Недопустимое время. 24:00 разрешено только для конца окна."); return null; }
    }
    private <T> void each(List<T> values, String prefix, java.util.function.BiConsumer<T, String> check) {
        if (values != null) for (int i = 0; i < values.size(); i++) if (values.get(i) != null) check.accept(values.get(i), prefix + "[" + i + "]");
    }
    private static void add(List<InputIssue> issues, String path, String code, String message) { issues.add(new InputIssue(path, code, message)); }
}
