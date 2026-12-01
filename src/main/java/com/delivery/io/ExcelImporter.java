package com.delivery.io;

import com.delivery.dto.InitializationData;
import com.delivery.dto.input.InputIssue;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellReference;
import java.nio.file.Path;
import java.util.*;

/** Четыре листа с типизированными ячейками. Формулы не вычисляются и не принимаются. */
public class ExcelImporter implements DataImporter<InitializationData> {
    @Override public InitializationData importData(Path path) throws Exception {
        List<InputIssue> issues = new ArrayList<>(); Map<String, String> locations = new HashMap<>();
        ObjectNode root = new ObjectMapper().createObjectNode();
        try (Workbook workbook = WorkbookFactory.create(path.toFile(), null, true)) {
            for (var section : InputDataSchema.SECTIONS) {
                Sheet sheet = workbook.getSheet(section.sheet()); ArrayNode items = root.putArray(section.key());
                locations.put(section.key(), "'" + section.sheet() + "'");
                if (sheet == null) { issues.add(new InputIssue("'" + section.sheet() + "'", "MISSING_SHEET", "Обязательный лист отсутствует.")); continue; }
                Row header = sheet.getRow(0); Map<String, Integer> columns = new HashMap<>();
                Map<String, InputDataSchema.Field> expected = new HashMap<>();
                for (var field : section.fields()) expected.put(field.header().toLowerCase(Locale.ROOT), field);
                if (header != null) for (Cell cell : header) {
                    if (empty(cell)) continue;
                    if (cell.getCellType() != CellType.STRING) { issue(issues, cell, "HEADER", "Заголовок должен быть текстом."); continue; }
                    String key = cell.getStringCellValue().trim().toLowerCase(Locale.ROOT);
                    if (!expected.containsKey(key)) { issue(issues, cell, "UNKNOWN_COLUMN", "Неизвестный столбец."); continue; }
                    if (columns.putIfAbsent(expected.get(key).key(), cell.getColumnIndex()) != null) issue(issues, cell, "DUPLICATE_COLUMN", "Заголовок столбца повторяется.");
                }
                for (var field : section.fields()) if (!columns.containsKey(field.key())) {
                    issues.add(new InputIssue("'" + sheet.getSheetName() + "'!1", "MISSING_COLUMN", "Отсутствует столбец «" + field.header() + "»."));
                }
                Set<Integer> knownColumns = new HashSet<>(columns.values());
                for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                    Row row = sheet.getRow(r); if (row == null) continue;
                    boolean nonempty = false; for (Cell cell : row) if (!empty(cell)) { nonempty = true; break; }
                    if (!nonempty) continue;
                    String itemPath = section.key() + "[" + items.size() + "]";
                    locations.put(itemPath, "'" + sheet.getSheetName() + "'!" + (r + 1));
                    ObjectNode item = items.addObject();
                    for (Cell cell : row) if (!empty(cell) && !knownColumns.contains(cell.getColumnIndex())) issue(issues, cell, "UNKNOWN_COLUMN", "Данные находятся в столбце без известного заголовка.");
                    for (var field : section.fields()) {
                        Integer col = columns.get(field.key()); if (col == null) continue;
                        Cell cell = row.getCell(col);
                        String address = "'" + sheet.getSheetName() + "'!" + CellReference.convertNumToColString(col) + (r + 1);
                        locations.put(itemPath + "." + field.key(), address);
                        try { item.set(field.key(), read(cell, field.kind())); }
                        catch (IllegalArgumentException exception) { issues.add(new InputIssue(address, "CELL_TYPE", exception.getMessage())); }
                    }
                }
            }
        } catch (org.apache.poi.EncryptedDocumentException exception) {
            throw new InputValidationException(List.of(new InputIssue(path.toString(), "ENCRYPTED", "Книга защищена паролем. Нужен незашифрованный файл.")));
        }
        if (!issues.isEmpty()) throw new InputValidationException(issues);
        return InputDataSchema.convert(root, key -> locations.getOrDefault(key, key));
    }

    private JsonNode read(Cell cell, InputDataSchema.Kind kind) {
        if (empty(cell)) return NullNode.instance;
        CellType type = cell.getCellType();
        if (type == CellType.FORMULA) throw new IllegalArgumentException("Формулы не допускаются: замените ячейку исходным значением.");
        if (type == CellType.ERROR) throw new IllegalArgumentException("Ячейка содержит ошибку Excel.");
        return switch (kind) {
            case TEXT -> {
                if (type != CellType.STRING) throw new IllegalArgumentException("Ожидается текст. Идентификаторы задавайте текстовыми ячейками.");
                yield TextNode.valueOf(cell.getStringCellValue());
            }
            case INTEGER, NUMBER -> {
                if (type != CellType.NUMERIC || !Double.isFinite(cell.getNumericCellValue())) throw new IllegalArgumentException("Ожидается числовая ячейка с конечным значением.");
                double value = cell.getNumericCellValue();
                if (kind == InputDataSchema.Kind.INTEGER) {
                    if (value != Math.rint(value) || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) throw new IllegalArgumentException("Ожидается целое число в диапазоне Java int.");
                    yield IntNode.valueOf((int) value);
                }
                yield DoubleNode.valueOf(value);
            }
            case BOOLEAN -> {
                if (type == CellType.BOOLEAN) yield BooleanNode.valueOf(cell.getBooleanCellValue());
                if (type == CellType.STRING) {
                    String value = cell.getStringCellValue().trim().toLowerCase(Locale.ROOT);
                    if (Set.of("да", "true").contains(value)) yield BooleanNode.TRUE;
                    if (Set.of("нет", "false").contains(value)) yield BooleanNode.FALSE;
                }
                throw new IllegalArgumentException("Ожидается логическое значение или текст Да/Нет (true/false).");
            }
            case TIME -> {
                if (type == CellType.STRING) yield TextNode.valueOf(cell.getStringCellValue());
                if (type != CellType.NUMERIC || !DateUtil.isCellDateFormatted(cell)) throw new IllegalArgumentException("Ожидается HH:mm или числовая ячейка времени Excel.");
                double value = cell.getNumericCellValue(); double minutes = value * 1440;
                if (!Double.isFinite(value) || value < 0 || value > 1 || Math.abs(minutes - Math.rint(minutes)) > 1e-7) throw new IllegalArgumentException("Время должно быть в пределах суток с точностью до минуты.");
                int minute = (int) Math.rint(minutes);
                yield TextNode.valueOf(String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60));
            }
        };
    }
    private boolean empty(Cell cell) { return cell == null || cell.getCellType() == CellType.BLANK || (cell.getCellType() == CellType.STRING && cell.getStringCellValue().isBlank()); }
    private void issue(List<InputIssue> issues, Cell cell, String code, String message) {
        issues.add(new InputIssue("'" + cell.getSheet().getSheetName() + "'!" + cell.getAddress().formatAsString(), code, message));
    }
}
