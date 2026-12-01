package com.delivery.io;

import com.delivery.dto.InitializationData;
import com.delivery.services.validation.InputValidationService;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import static org.junit.jupiter.api.Assertions.*;

class InputDataLoaderTest {
    @TempDir Path temp;
    private final ObjectMapper mapper = new ObjectMapper();
    private ObjectNode valid() throws Exception { return (ObjectNode) mapper.readTree(Path.of("data/input/delivery-data.json").toFile()); }
    private Path json(JsonNode node) throws Exception { Path file = temp.resolve("input-" + UUID.randomUUID() + ".json"); mapper.writeValue(file.toFile(), node); return file; }
    private boolean has(InputValidationException exception, String code) { return exception.getIssues().stream().anyMatch(i -> i.code().equals(code)); }

    @Test void importsEquivalentJsonAndExcelIncludingNativeTimeCells() throws Exception {
        InitializationData json = new InputDataLoader().load(Path.of("data/input/delivery-data.json"));
        InitializationData excel = new InputDataLoader().load(Path.of("data/input/delivery-data.xlsx"));
        assertEquals(json.getStores().get(0).getId(), excel.getStores().get(0).getId());
        assertEquals(json.getStores().get(0).getName(), excel.getStores().get(0).getName());
        assertEquals(json.getStores().get(0).getLatitude(), excel.getStores().get(0).getLatitude(), 1e-10);
        assertEquals(json.getStores().get(0).getLongitude(), excel.getStores().get(0).getLongitude(), 1e-10);
        assertEquals("O001", excel.getOrders().get(0).getId());
        assertEquals(15, excel.getOrders().get(0).getQuantity());
        assertEquals(100, excel.getVehicles().get(0).getCapacity());
        assertTrue(excel.getVehicles().get(0).getAvailable());
        assertEquals("09:00", excel.getTimeWindows().get(0).getStart());
        assertEquals("12:00", excel.getTimeWindows().get(0).getEnd());
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-field", "missing-collection", "null-object", "unknown-field", "numeric-id", "string-number", "fraction-quantity", "boolean-string", "unknown-store", "duplicate-id", "collision", "blank-name", "latitude", "capacity", "cost", "priority", "quantity", "time", "overnight", "start-midnight-end"})
    void rejectsMalformedJsonAndDomainValues(String scenario) throws Exception {
        ObjectNode root = valid(); String code;
        ObjectNode order = (ObjectNode) root.withArray("orders").get(0);
        ObjectNode store = (ObjectNode) root.withArray("stores").get(0);
        ObjectNode vehicle = (ObjectNode) root.withArray("vehicles").get(0);
        ObjectNode window = (ObjectNode) root.withArray("timeWindows").get(0);
        switch (scenario) {
            case "missing-field" -> { store.remove("latitude"); code = "REQUIRED"; }
            case "missing-collection" -> { root.remove("orders"); code = "REQUIRED_COLLECTION"; }
            case "null-object" -> { root.withArray("stores").addNull(); code = "STRUCTURE"; }
            case "unknown-field" -> { order.put("quanity", 1); code = "UNKNOWN_FIELD"; }
            case "numeric-id" -> { order.put("id", 123); code = "TYPE"; }
            case "string-number" -> { order.put("quantity", "15"); code = "TYPE"; }
            case "fraction-quantity" -> { order.put("quantity", 1.5); code = "TYPE"; }
            case "boolean-string" -> { vehicle.put("available", "false"); code = "TYPE"; }
            case "unknown-store" -> { order.put("storeId", "MISSING"); code = "UNKNOWN_STORE"; }
            case "duplicate-id" -> { root.withArray("orders").add(order.deepCopy()); code = "DUPLICATE_ID"; }
            case "collision" -> { ObjectNode second = store.deepCopy(); store.put("id", "a/b"); second.put("id", "a?b"); root.withArray("stores").add(second); code = "AGENT_NAME_COLLISION"; }
            case "blank-name" -> { store.put("name", " "); code = "REQUIRED"; }
            case "latitude" -> { store.put("latitude", 91); code = "RANGE"; }
            case "capacity" -> { vehicle.put("capacity", 0); code = "RANGE"; }
            case "cost" -> { vehicle.put("costPerKm", -1); code = "RANGE"; }
            case "priority" -> { order.put("priority", -1); code = "RANGE"; }
            case "quantity" -> { order.put("quantity", 0); code = "RANGE"; }
            case "time" -> { window.put("start", "9:00"); code = "TIME"; }
            case "overnight" -> { window.put("start", "23:00"); window.put("end", "01:00"); code = "TIME_RANGE"; }
            default -> { window.put("start", "24:00"); code = "TIME"; }
        }
        InputValidationException exception = assertThrows(InputValidationException.class, () -> new InputDataLoader().load(json(root)));
        assertTrue(has(exception, code), exception.getMessage());
        assertFalse(exception.getIssues().get(0).location().isBlank());
    }

    @Test void rejectsDuplicateJsonKeysTrailingValuesAndNonfiniteNumbers() throws Exception {
        for (String invalid : List.of("{\"stores\":[],\"stores\":[]}", "{} {}")) {
            Path file = temp.resolve("bad.json"); Files.writeString(file, invalid);
            assertTrue(has(assertThrows(InputValidationException.class, () -> new InputDataLoader().load(file)), "JSON_SYNTAX"));
        }
        Path nonfinite = temp.resolve("nonfinite.json"); Files.writeString(nonfinite, valid().toString().replace("55.751244", "1e999"));
        assertThrows(InputValidationException.class, () -> new InputDataLoader().load(nonfinite));
    }

    @Test void acceptsEmptyArraysFalseZeroCoordinatesAndEndOfDay() throws Exception {
        ObjectNode root = valid(); ((ObjectNode) root.withArray("vehicles").get(0)).put("available", false);
        ((ObjectNode) root.withArray("stores").get(0)).put("latitude", 0).put("longitude", 0);
        ((ObjectNode) root.withArray("timeWindows").get(0)).put("end", "24:00");
        assertFalse(new InputDataLoader().load(json(root)).getVehicles().get(0).getAvailable());
        ObjectNode empty = mapper.createObjectNode(); for (var section : InputDataSchema.SECTIONS) empty.putArray(section.key());
        assertTrue(new InputDataLoader().load(json(empty)).getOrders().isEmpty());
    }

    private Path excel(Consumer<Workbook> mutate) throws Exception {
        Path file = temp.resolve(UUID.randomUUID() + ".xlsx");
        try (var input = Files.newInputStream(Path.of("data/input/delivery-data.xlsx")); Workbook workbook = WorkbookFactory.create(input)) {
            mutate.accept(workbook);
            try (var output = Files.newOutputStream(file)) { workbook.write(output); }
        }
        return file;
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-sheet", "missing-header", "duplicate-header", "unknown-column", "blank", "formula", "error-cell", "numeric-id", "fraction", "boolean", "seconds", "date", "reference"})
    void rejectsInvalidExcelWithSheetAndCellLocations(String scenario) throws Exception {
        Path file = excel(workbook -> {
            Sheet orders = workbook.getSheet("Заказы"); Sheet windows = workbook.getSheet("Окна");
            switch (scenario) {
                case "missing-sheet" -> workbook.removeSheetAt(workbook.getSheetIndex("Окна"));
                case "missing-header" -> orders.getRow(0).getCell(2).setBlank();
                case "duplicate-header" -> orders.getRow(0).getCell(1).setCellValue("ID");
                case "unknown-column" -> orders.getRow(0).createCell(5).setCellValue("Неизвестный");
                case "blank" -> orders.getRow(1).getCell(2).setBlank();
                case "formula" -> orders.getRow(1).getCell(2).setCellFormula("10+5");
                case "error-cell" -> orders.getRow(1).getCell(2).setCellErrorValue(FormulaError.DIV0.getCode());
                case "numeric-id" -> orders.getRow(1).getCell(0).setCellValue(123);
                case "fraction" -> orders.getRow(1).getCell(2).setCellValue(1.5);
                case "boolean" -> workbook.getSheet("Автомобили").getRow(1).getCell(3).setCellValue("возможно");
                case "seconds" -> windows.getRow(1).getCell(2).setCellValue(.375 + 1.0 / 86400);
                case "date" -> windows.getRow(1).getCell(2).setCellValue(45000);
                case "reference" -> orders.getRow(1).getCell(3).setCellValue("MISSING");
            }
        });
        var exception = assertThrows(InputValidationException.class, () -> new InputDataLoader().load(file));
        assertTrue(exception.getIssues().stream().anyMatch(i -> i.location().contains("Заказы") || i.location().contains("Окна") || i.location().contains("Автомобили")), exception.getMessage());
        if (scenario.equals("reference")) assertTrue(exception.getIssues().stream().anyMatch(i -> i.location().equals("'Заказы'!D2")));
        if (scenario.equals("formula")) assertTrue(exception.getMessage().contains("Формулы не допускаются"));
    }

    @Test void acceptsHeaderReorderingBlankRowsNativeBooleansAndMidnightEnd() throws Exception {
        Path file = excel(workbook -> {
            Sheet orders = workbook.getSheet("Заказы");
            orders.getRow(0).getCell(0).setCellValue("Товар"); orders.getRow(0).getCell(1).setCellValue("ID");
            orders.getRow(1).getCell(0).setCellValue("P001"); orders.getRow(1).getCell(1).setCellValue("0001");
            orders.createRow(50).createCell(0).setBlank();
            workbook.getSheet("Автомобили").getRow(1).getCell(3).setCellValue(false);
            workbook.getSheet("Окна").getRow(1).getCell(3).setCellValue(1);
            workbook.createSheet("Примечания").createRow(0).createCell(0).setCellValue("Пояснение к примеру");
        });
        var data = new InputDataLoader().load(file);
        assertEquals("0001", data.getOrders().get(0).getId()); assertEquals(1, data.getOrders().size());
        assertFalse(data.getVehicles().get(0).getAvailable()); assertEquals("24:00", data.getTimeWindows().get(0).getEnd());
    }

    @Test void readsLegacyXlsAndReportsMissingUnsupportedAndCorruptFiles() throws Exception {
        Path file = temp.resolve("legacy.xls"); ObjectNode source = valid();
        try (Workbook workbook = new HSSFWorkbook()) {
            for (var section : InputDataSchema.SECTIONS) {
                Sheet sheet = workbook.createSheet(section.sheet()); Row header = sheet.createRow(0); Row row = sheet.createRow(1);
                for (int c = 0; c < section.fields().size(); c++) {
                    var field = section.fields().get(c); header.createCell(c).setCellValue(field.header());
                    JsonNode value = source.get(section.key()).get(0).get(field.key()); Cell cell = row.createCell(c);
                    if (value.isNumber()) cell.setCellValue(value.doubleValue()); else if (value.isBoolean()) cell.setCellValue(value.booleanValue()); else cell.setCellValue(value.textValue());
                }
            }
            try (var output = Files.newOutputStream(file)) { workbook.write(output); }
        }
        assertEquals(15, new InputDataLoader().load(file).getOrders().get(0).getQuantity());
        assertTrue(has(assertThrows(InputValidationException.class, () -> new InputDataLoader().load(temp.resolve("absent.json"))), "INPUT_FILE"));
        Path unsupported = temp.resolve("input.csv"); Files.writeString(unsupported, "a,b");
        assertTrue(has(assertThrows(InputValidationException.class, () -> new InputDataLoader().load(unsupported)), "UNSUPPORTED_FORMAT"));
        Path corrupt = temp.resolve("corrupt.xlsx"); Files.writeString(corrupt, "not an Excel file");
        assertTrue(has(assertThrows(InputValidationException.class, () -> new InputDataLoader().load(corrupt)), "READ_ERROR"));
    }

    @Test void directDomainValidationDetectsNullCollectionsObjectsAndNonfiniteNumbers() throws Exception {
        assertFalse(new InputValidationService().validate(new InitializationData()).isEmpty());
        var data = new InputDataLoader().load(Path.of("data/input/delivery-data.json"));
        data.getStores().get(0).setLatitude(Double.NaN); data.getVehicles().get(0).setCapacity(Double.POSITIVE_INFINITY);
        data.setOrders(Arrays.asList(data.getOrders().get(0), null));
        assertTrue(new InputValidationService().validate(data).size() >= 3);
    }
}
