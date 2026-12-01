package com.delivery.io;

import com.delivery.dto.InitializationData;
import com.delivery.dto.input.InputIssue;
import com.delivery.services.validation.InputValidationService;
import com.fasterxml.jackson.databind.*;
import java.util.*;
import java.util.function.Function;

/** Единый контракт JSON и листов Excel. Значения не преобразуются из строк в числа неявно. */
public final class InputDataSchema {
    public enum Kind { TEXT, INTEGER, NUMBER, BOOLEAN, TIME }
    public record Field(String key, String header, Kind kind) {}
    public record Section(String key, String sheet, List<Field> fields) {}
    public static final List<Section> SECTIONS = List.of(
            new Section("stores", "Магазины", List.of(f("id", "ID", Kind.TEXT), f("name", "Название", Kind.TEXT),
                    f("address", "Адрес", Kind.TEXT), f("latitude", "Широта", Kind.NUMBER), f("longitude", "Долгота", Kind.NUMBER))),
            new Section("orders", "Заказы", List.of(f("id", "ID", Kind.TEXT), f("productId", "Товар", Kind.TEXT),
                    f("quantity", "Количество", Kind.INTEGER), f("storeId", "Магазин", Kind.TEXT), f("priority", "Приоритет", Kind.INTEGER))),
            new Section("vehicles", "Автомобили", List.of(f("id", "ID", Kind.TEXT), f("capacity", "Вместимость", Kind.NUMBER),
                    f("costPerKm", "Стоимость за км", Kind.NUMBER), f("available", "Доступен", Kind.BOOLEAN))),
            new Section("timeWindows", "Окна", List.of(f("id", "ID", Kind.TEXT), f("storeId", "Магазин", Kind.TEXT),
                    f("start", "Начало", Kind.TIME), f("end", "Конец", Kind.TIME))));
    private static Field f(String key, String header, Kind kind) { return new Field(key, header, kind); }
    private InputDataSchema() {}

    public static InitializationData convert(JsonNode root, Function<String, String> location) {
        List<InputIssue> issues = new ArrayList<>();
        if (root == null || !root.isObject()) {
            throw new InputValidationException(List.of(new InputIssue(location.apply("$"), "STRUCTURE", "Ожидается объект с четырьмя коллекциями.")));
        }
        Set<String> sections = new HashSet<>(); SECTIONS.forEach(s -> sections.add(s.key()));
        root.fieldNames().forEachRemaining(key -> {
            if (!sections.contains(key)) issues.add(new InputIssue(location.apply(key), "UNKNOWN_FIELD", "Неизвестная коллекция."));
        });
        for (Section section : SECTIONS) {
            JsonNode array = root.get(section.key());
            if (array == null || !array.isArray()) {
                issues.add(new InputIssue(location.apply(section.key()), "REQUIRED_COLLECTION", "Требуется массив, в том числе [] для пустого набора."));
                continue;
            }
            Set<String> fields = new HashSet<>(); section.fields().forEach(f -> fields.add(f.key()));
            for (int i = 0; i < array.size(); i++) {
                JsonNode item = array.get(i); String path = section.key() + "[" + i + "]";
                if (!item.isObject()) { issues.add(new InputIssue(location.apply(path), "STRUCTURE", "Ожидается объект.")); continue; }
                item.fieldNames().forEachRemaining(key -> {
                    if (!fields.contains(key)) issues.add(new InputIssue(location.apply(path + "." + key), "UNKNOWN_FIELD", "Неизвестное поле."));
                });
                for (Field field : section.fields()) {
                    JsonNode value = item.get(field.key()); String cell = location.apply(path + "." + field.key());
                    if (value == null || value.isNull()) {
                        issues.add(new InputIssue(cell, "REQUIRED", "Обязательное поле не заполнено.")); continue;
                    }
                    boolean valid = switch (field.kind()) {
                        case TEXT, TIME -> value.isTextual();
                        case INTEGER -> value.isIntegralNumber() && value.canConvertToInt();
                        case NUMBER -> value.isNumber() && Double.isFinite(value.doubleValue());
                        case BOOLEAN -> value.isBoolean();
                    };
                    if (!valid) issues.add(new InputIssue(cell, "TYPE", switch (field.kind()) {
                        case TEXT, TIME -> "Ожидается текстовое значение.";
                        case INTEGER -> "Ожидается целое число в диапазоне Java int.";
                        case NUMBER -> "Ожидается конечное число.";
                        case BOOLEAN -> "Ожидается логическое значение true/false.";
                    }));
                }
            }
        }
        if (!issues.isEmpty()) throw new InputValidationException(issues);
        InitializationData data = new ObjectMapper().convertValue(root, InitializationData.class);
        var domain = new InputValidationService().validate(data);
        if (!domain.isEmpty()) throw new InputValidationException(domain.stream()
                .map(issue -> new InputIssue(location.apply(issue.location()), issue.code(), issue.message())).toList());
        return data;
    }
}
