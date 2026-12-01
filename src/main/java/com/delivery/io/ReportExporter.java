package com.delivery.io;

import com.delivery.domain.model.*;
import com.delivery.dto.export.ReportSnapshot;
import com.delivery.dto.optimization.PlanScore;
import com.delivery.dto.scheduling.OrderPlanningResult;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Function;

/** CSV и Excel из одного набора таблиц. Исходные идентификаторы сохраняются строками. */
public class ReportExporter {
    private record Column(String label, int width) {}
    private record Minute(int value) {}
    private record Table(String fileName, String name, String note, List<Column> columns, List<List<Object>> rows) {}

    public List<Path> exportCsv(ReportSnapshot snapshot, Path directory) throws IOException {
        Files.createDirectories(directory);
        List<Path> files = new ArrayList<>();
        for (Table table : tables(snapshot)) {
            Path path = directory.resolve(table.fileName() + ".csv");
            try (Writer writer = new BufferedWriter(new OutputStreamWriter(
                    Files.newOutputStream(path, StandardOpenOption.CREATE_NEW), StandardCharsets.UTF_8))) {
                writer.write('\ufeff');
                csvRow(writer, table.columns().stream().map(c -> (Object) c.label()).toList());
                for (List<Object> row : table.rows()) csvRow(writer, row);
            }
            files.add(path);
        }
        return List.copyOf(files);
    }

    public void exportExcel(ReportSnapshot snapshot, Path destination) throws IOException {
        List<Table> tables = tables(snapshot);
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            workbook.getProperties().getCoreProperties().setTitle("План доставки и результаты проверки");
            workbook.getProperties().getCoreProperties().setCreator("Delivery Multi-Agent System");
            Styles styles = new Styles(workbook);
            for (Table table : tables) writeSheet(workbook, table, styles);
            try (OutputStream stream = Files.newOutputStream(destination, StandardOpenOption.CREATE_NEW)) {
                workbook.write(stream);
            }
        } catch (IllegalArgumentException exception) {
            throw new IOException("Не удалось сформировать Excel: " + exception.getMessage(), exception);
        }
    }

    private List<Table> tables(ReportSnapshot snapshot) {
        DeliveryPlan plan = snapshot.plan();
        var input = snapshot.input();
        Map<String, Order> orders = index(input == null ? null : input.getOrders(), Order::getId);
        Map<String, Store> stores = index(input == null ? null : input.getStores(), Store::getId);
        Map<String, TimeWindow> windows = index(input == null ? null : input.getTimeWindows(), TimeWindow::getId);
        List<List<Object>> summary = new ArrayList<>();
        long assigned = plan.getResults().stream().filter(r -> r.assignment() != null).count();
        boolean usable = snapshot.failureReason() == null && plan.getValidationReport() != null
                && plan.getValidationReport().isValid() && Set.of("DRAFT", "PARTIAL", "UNPLACED").contains(text(plan.getStatus()));
        summary.add(row("Идентификатор плана", plan.getId()));
        summary.add(row("Статус", planStatus(plan.getStatus())));
        summary.add(row("Код статуса", plan.getStatus()));
        summary.add(row("Результат", usable ? "Завершён в рамках модели разгрузки" : "Диагностический отчёт. План не завершён"));
        summary.add(row("Проверка ограничений", plan.getValidationReport() == null ? "Не выполнялась / состояние неопределённо"
                : plan.getValidationReport().isValid() ? "Нарушений нет" : "Обнаружены нарушения"));
        summary.add(row("Исходных заказов", input == null || input.getOrders() == null ? null : input.getOrders().size()));
        summary.add(row("Результатов заказов", plan.getResults().size()));
        summary.add(row("Назначено", assigned));
        summary.add(row("Не назначено (явный результат)", plan.getResults().size() - assigned));
        summary.add(row("Маршрутов", plan.getRoutes().size()));
        summary.add(row("Нарушений", plan.getValidationReport() == null ? null : plan.getValidationReport().violations().size()));
        summary.add(row("Длительность разгрузки, мин", snapshot.planningOptions() == null ? null : snapshot.planningOptions().serviceMinutes()));
        summary.add(row("Время перемещения", snapshot.schemaVersion() >= 2
                ? "По координатам магазинов и средней скорости. Без дорожной сети" : "В снимке схемы 1 перемещения не моделировались"));
        summary.add(row("Ошибка выполнения", snapshot.failureReason()));
        summary.add(row("Вес равномерности загрузки", snapshot.optimizationOptions() == null ? null : snapshot.optimizationOptions().loadWeight()));
        summary.add(row("Вес свободной вместимости", snapshot.optimizationOptions() == null ? null : snapshot.optimizationOptions().capacityWeight()));
        if (plan.getOptimizationReport() != null) {
            var optimization = plan.getOptimizationReport();
            summary.add(row("Улучшение применено", optimization.applied() ? "Да" : "Нет"));
            summary.add(row("Завершение оптимизации", stopReason(optimization.stopReason())));
            summary.add(row("Рассмотрено вариантов", optimization.candidatesEvaluated()));
            summary.add(row("Принято переносов поиска", optimization.acceptedMoves()));
        } else summary.add(row("Оптимизация", "Не выполнялась / не завершена"));

        summary.add(row("Средняя скорость, км/ч", snapshot.schemaVersion() < 2 || snapshot.planningOptions() == null ? null : snapshot.planningOptions().averageSpeedKmh()));
        summary.add(row("Первый участок от склада", "Не задан: координаты склада отсутствуют"));
        List<List<Object>> assignments = new ArrayList<>();
        for (OrderPlanningResult result : plan.getResults()) {
            var a = result.assignment();
            Order order = orders.get(result.orderId());
            String storeId = a != null ? a.storeId() : order == null ? null : order.getStoreId();
            Store store = stores.get(storeId);
            TimeWindow window = a == null ? null : windows.get(a.timeWindowId());
            Object quantity = null;
            if (a != null) quantity = a.quantity();
            else if (order != null) quantity = order.getQuantity();
            assignments.add(row(result.orderId(), result.assignment() == null ? "Не назначен" : "Назначен", storeId,
                    store == null ? null : store.getName(), a == null ? null : a.vehicleId(), a == null ? null : a.timeWindowId(),
                    quantity,
                    a == null ? null : new Minute(a.startMinute()), a == null ? null : new Minute(a.endMinute()),
                    window == null ? null : windowTime(window.getStart()), window == null ? null : windowTime(window.getEnd()), result.reason(),
                    a == null ? null : a.reservationId()));
        }
        List<List<Object>> routes = new ArrayList<>();
        for (Route route : plan.getRoutes()) {
          DeliveryAssignment previous = null;
          for (RouteStop stop : route.getStops()) {
            var a = stop.assignment();
            Object distance = null, travelMinutes = null, arrival = null;
            String travelNote = previous == null ? "Первый участок от склада не задан" : "По координатам без дорожной сети";
            if (snapshot.schemaVersion() >= 2 && previous != null && a != null && snapshot.planningOptions() != null) {
                try {
                    var travel = new com.delivery.services.travel.TravelTimeService();
                    distance = travel.distanceKm(previous.storeId(), a.storeId(), stores);
                    int minutes = travel.minutes(previous.storeId(), a.storeId(), stores, snapshot.planningOptions().averageSpeedKmh());
                    travelMinutes = minutes;
                    if ((long) previous.endMinute() + minutes < Integer.MAX_VALUE) arrival = new Minute(previous.endMinute() + minutes);
                } catch (IllegalArgumentException exception) { travelNote = exception.getMessage(); }
            }
            routes.add(row(route.getId(), route.getVehicleId(), stop.sequence(), a == null ? null : a.orderId(),
                    a == null ? null : a.storeId(), a == null ? null : a.timeWindowId(), a == null ? null : a.quantity(),
                    a == null ? null : new Minute(a.startMinute()), a == null ? null : new Minute(a.endMinute()),
                    a == null ? null : a.reservationId(), distance, travelMinutes, arrival, travelNote));
            previous = a;
          }
        }
        List<List<Object>> violations = new ArrayList<>();
        if (plan.getValidationReport() != null) for (var violation : plan.getValidationReport().violations()) {
            violations.add(row(violation.code().name(), violation.orderId(), violation.resourceId(), violation.message()));
        }
        List<List<Object>> optimization = new ArrayList<>();
        if (plan.getOptimizationReport() != null) {
            PlanScore before = plan.getOptimizationReport().initialScore();
            PlanScore after = plan.getOptimizationReport().finalScore();
            if (before != null && after != null) {
                optimization.add(row("Неназначенные заказы", before.unplacedOrders(), after.unplacedOrders(), "Сначала сравнивается количество"));
                optimization.add(row("Приоритет неназначенных", before.unplacedPriority(), after.unplacedPriority(), "Сумма 1 + max(0, priority)"));
                optimization.add(row("W: транспортные затраты", before.w(), after.w(), "Отключено: нет дорожных данных"));
                optimization.add(row("L: неравномерность загрузки", before.l(), after.l(), "Нормированная дисперсия загрузки доступных машин"));
                optimization.add(row("G: нарушения окон", before.g(), after.g(), "Нарушенные варианты не принимаются"));
                optimization.add(row("T: нежелательное время", before.t(), after.t(), "Отключено: нет временных предпочтений"));
                optimization.add(row("R: свободная вместимость", before.r(), after.r(), "Средняя свободная доля используемых машин"));
                optimization.add(row("F: взвешенная оценка", before.objective(), after.objective(), "Меньше — лучше при той же полноте обслуживания"));
            }
        }
        return List.of(
                new Table("summary", "Сводка", "План доставки. Перемещения оценены по координатам без дорожной сети", List.of(c("Показатель", 42), c("Значение", 85)), summary),
                new Table("assignments", "Назначения", "Все обработанные заказы, включая причины неназначения", List.of(c("Заказ", 20), c("Статус", 17), c("Магазин", 18), c("Название магазина", 28), c("Автомобиль", 18), c("Окно", 18), c("Количество", 14), c("Начало разгрузки", 17), c("Конец разгрузки", 17), c("Начало окна", 16), c("Конец окна", 16), c("Причина неназначения", 54), c("Ключ брони", 40)), assignments),
                new Table("routes", "Маршруты", "Фактический состав представленного плана. Статус и пригодность указаны в сводке", List.of(c("Маршрут", 40), c("Автомобиль", 18), c("Остановка", 13), c("Заказ", 20), c("Магазин", 18), c("Окно", 18), c("Количество", 14), c("Начало разгрузки", 17), c("Конец разгрузки", 17), c("Ключ брони", 40), c("От предыдущего магазина, км", 24), c("В пути, мин", 16), c("Возможно прибытие", 20), c("Модель перемещения", 48)), routes),
                new Table("violations", "Нарушения", plan.getValidationReport() == null ? "Проверка не выполнена или состояние неопределённо" : violations.isEmpty() ? "Проверка выполнена: нарушений нет" : "Нарушения независимой проверки плана", List.of(c("Код нарушения", 34), c("Заказ", 20), c("Ресурс", 40), c("Описание", 86)), violations),
                new Table("optimization", "Оптимизация", plan.getOptimizationReport() == null ? "Оптимизация не выполнялась или не завершена" : stopReason(plan.getOptimizationReport().stopReason()), List.of(c("Показатель", 38), c("До", 18), c("После", 18), c("Определение", 72)), optimization));
    }

    private static Column c(String label, int width) { return new Column(label, width); }
    private static List<Object> row(Object... values) { return Arrays.asList(values); }
    private static String text(Object value) { return value == null ? "" : value.toString(); }
    private static Object windowTime(String value) {
        try { return new Minute(com.delivery.services.scheduling.PlacementRules.minute(value)); }
        catch (RuntimeException exception) { return value; }
    }
    private static String time(int minute) { return String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60); }
    private static String planStatus(String code) {
        return switch (text(code)) {
            case "DRAFT" -> "Черновой план сформирован";
            case "PARTIAL" -> "Назначена часть заказов";
            case "UNPLACED" -> "Заказы не назначены";
            case "FAILED" -> "Ошибка выполнения";
            case "REQUIRES_REPLANNING" -> "Требуется переразмещение";
            default -> text(code);
        };
    }
    private static String stopReason(String code) {
        return switch (text(code)) {
            case "LOCAL_MINIMUM" -> "Нет улучшений в текущем поиске";
            case "ITERATION_LIMIT" -> "Достигнут лимит проходов";
            case "CANDIDATE_LIMIT" -> "Достигнут лимит вариантов";
            case "TIME_LIMIT" -> "Достигнут лимит времени";
            case "APPLY_FAILED_RESTORED" -> "Новый план отклонён, исходный восстановлен";
            case "OPTIMIZER_UNAVAILABLE" -> "Оптимизатор недоступен";
            case "OPTIMIZER_ERROR" -> "Ошибка предложения оптимизатора";
            case "OPTIMIZER_TIMEOUT" -> "Истёк срок ответа оптимизатора";
            default -> text(code);
        };
    }
    private static <T> Map<String, T> index(List<T> values, Function<T, String> key) {
        Map<String, T> result = new HashMap<>();
        if (values != null) for (T value : values) if (value != null) result.putIfAbsent(key.apply(value), value);
        return result;
    }

    private void csvRow(Writer writer, List<Object> row) throws IOException {
        for (int i = 0; i < row.size(); i++) {
            if (i > 0) writer.write(';');
            Object value = row.get(i);
            String cell = value instanceof Minute minute ? time(minute.value()) : text(value);
            if (value instanceof String) {
                String stripped = cell.stripLeading();
                if ((!stripped.isEmpty() && "=+-@".indexOf(stripped.charAt(0)) >= 0)
                        || (!cell.isEmpty() && "\t\r\n".indexOf(cell.charAt(0)) >= 0)) cell = "'" + cell;
            }
            writer.write('"'); writer.write(cell.replace("\"", "\"\"")); writer.write('"');
        }
        writer.write("\r\n");
    }

    private void writeSheet(XSSFWorkbook workbook, Table table, Styles styles) throws IOException {
        if (table.rows().size() > 1_048_572) throw new IOException("Слишком много строк для одного листа Excel.");
        Sheet sheet = workbook.createSheet(table.name());
        sheet.setDisplayGridlines(false);
        sheet.createFreezePane(table.columns().size() > 2 ? 2 : 0, 4);
        sheet.setDefaultRowHeightInPoints(23);
        Row title = sheet.createRow(0); title.setHeightInPoints(29);
        Cell titleCell = title.createCell(0); titleCell.setCellValue(table.name()); titleCell.setCellStyle(styles.title);
        sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, table.columns().size() - 1));
        Row note = sheet.createRow(1); note.setHeightInPoints(30);
        Cell noteCell = note.createCell(0); noteCell.setCellValue(table.note()); noteCell.setCellStyle(styles.note);
        sheet.addMergedRegion(new CellRangeAddress(1, 1, 0, table.columns().size() - 1));
        Row header = sheet.createRow(3); header.setHeightInPoints(34);
        for (int i = 0; i < table.columns().size(); i++) {
            sheet.setColumnWidth(i, table.columns().get(i).width() * 256);
            Cell cell = header.createCell(i); cell.setCellValue(table.columns().get(i).label()); cell.setCellStyle(styles.header);
        }
        for (int r = 0; r < table.rows().size(); r++) {
            Row excelRow = sheet.createRow(r + 4);
            List<Object> values = table.rows().get(r);
            int lines = 1;
            for (int col = 0; col < values.size(); col++) {
                Object value = values.get(col);
                Cell cell = excelRow.createCell(col);
                if (value instanceof Minute minute) {
                    cell.setCellValue(minute.value() / 1440.0); cell.setCellStyle(styles.time[r % 2]);
                } else if (value instanceof Number number) {
                    cell.setCellValue(number.doubleValue());
                    cell.setCellStyle(value instanceof Float || value instanceof Double ? styles.decimal[r % 2] : styles.integer[r % 2]);
                } else {
                    String content = text(value);
                    if (content.length() > 32767) throw new IOException("Значение превышает лимит 32767 символов в ячейке Excel.");
                    if (content.isEmpty()) cell.setBlank();
                    else cell.setCellValue(content);
                    cell.setCellStyle(styles.body[r % 2]);
                    int cellLines = 0;
                    for (String line : content.split("\\R", -1)) cellLines += Math.max(1, (line.length() + table.columns().get(col).width() - 1) / table.columns().get(col).width());
                    lines = Math.max(lines, cellLines);
                }
            }
            excelRow.setHeightInPoints(Math.min(409, Math.max(23, lines * 16 + 6)));
        }
        if (!"Сводка".equals(table.name())) sheet.setAutoFilter(new CellRangeAddress(3, Math.max(3, table.rows().size() + 3), 0, table.columns().size() - 1));
        sheet.setRepeatingRows(new CellRangeAddress(0, 3, -1, -1));
        sheet.getPrintSetup().setLandscape(true); sheet.getPrintSetup().setFitWidth((short) 1); sheet.getPrintSetup().setFitHeight((short) 0);
        sheet.setFitToPage(true);
    }

    private static final class Styles {
        final CellStyle title, note, header;
        final CellStyle[] body = new CellStyle[2], integer = new CellStyle[2], decimal = new CellStyle[2], time = new CellStyle[2];
        Styles(XSSFWorkbook workbook) {
            Font font = workbook.createFont(); font.setFontName("Aptos"); font.setFontHeightInPoints((short) 11);
            Font big = workbook.createFont(); big.setFontName("Aptos"); big.setFontHeightInPoints((short) 16); big.setBold(true); big.setColor(IndexedColors.DARK_BLUE.getIndex());
            title = workbook.createCellStyle(); title.setFont(big);
            note = workbook.createCellStyle(); note.setFont(font); note.setWrapText(true); note.setVerticalAlignment(VerticalAlignment.CENTER);
            Font white = workbook.createFont(); white.setFontName("Aptos"); white.setFontHeightInPoints((short) 11); white.setBold(true); white.setColor(IndexedColors.WHITE.getIndex());
            header = workbook.createCellStyle(); header.setFont(white); header.setWrapText(true); header.setVerticalAlignment(VerticalAlignment.CENTER); header.setAlignment(HorizontalAlignment.CENTER);
            header.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex()); header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            for (int i = 0; i < 2; i++) {
                body[i] = workbook.createCellStyle(); body[i].setFont(font); body[i].setWrapText(true); body[i].setVerticalAlignment(VerticalAlignment.TOP);
                if (i == 1) { body[i].setFillForegroundColor(IndexedColors.LIGHT_CORNFLOWER_BLUE.getIndex()); body[i].setFillPattern(FillPatternType.SOLID_FOREGROUND); }
                integer[i] = workbook.createCellStyle(); integer[i].cloneStyleFrom(body[i]); integer[i].setDataFormat(workbook.createDataFormat().getFormat("#,##0")); integer[i].setAlignment(HorizontalAlignment.RIGHT);
                decimal[i] = workbook.createCellStyle(); decimal[i].cloneStyleFrom(integer[i]); decimal[i].setDataFormat(workbook.createDataFormat().getFormat("0.000000"));
                time[i] = workbook.createCellStyle(); time[i].cloneStyleFrom(integer[i]); time[i].setDataFormat(workbook.createDataFormat().getFormat("[h]:mm"));
            }
        }
    }
}
