package com.delivery.io;

import com.delivery.domain.model.DeliveryPlan;
import com.delivery.domain.model.Route;
import com.delivery.dto.ObjectiveScoreBreakdown;
import com.delivery.dto.OptimizationResult;
import com.delivery.dto.OrderAssignmentResult;
import com.delivery.services.validation.ConstraintViolation;
import com.delivery.services.validation.ValidationResult;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Экспорт итогового плана доставки и отчёта в CSV и Excel (XLSX) (Этап 8).
 */
public class ReportExporter {

    private static final String[] ASSIGNMENT_HEADERS = {
            "Plan ID",
            "Plan Status",
            "Route ID",
            "Vehicle ID",
            "Stop #",
            "Order ID",
            "Store ID",
            "Quantity",
            "Priority",
            "Order Status",
            "Time Window ID",
            "Window Start",
            "Window End",
            "Reason"
    };

    /**
     * Базовый метод экспорта CSV для обратной совместимости.
     */
    public void exportCsv(Path destination) throws IOException {
        exportCsv(destination, null, null, null);
    }

    /**
     * Базовый метод экспорта Excel для обратной совместимости.
     */
    public void exportExcel(Path destination) throws IOException {
        exportExcel(destination, null, null, null);
    }

    /**
     * Экспортирует итоговый план доставки, проверку ограничений и метрики оптимизации в CSV.
     */
    public void exportCsv(
            Path destination,
            DeliveryPlan plan,
            ValidationResult validationResult,
            OptimizationResult optimizationResult
    ) throws IOException {
        if (destination == null) {
            throw new IllegalArgumentException("Путь назначения CSV не должен быть null.");
        }
        ensureParentDirectory(destination);

        try (BufferedWriter writer = Files.newBufferedWriter(destination, StandardCharsets.UTF_8)) {
            writer.write(String.join(",", ASSIGNMENT_HEADERS));
            writer.newLine();

            if (plan != null) {
                String planId = safe(plan.getId());
                String planStatus = safe(plan.getStatus());

                List<Route> routes = plan.getRoutes() != null ? plan.getRoutes() : Collections.emptyList();
                for (Route route : routes) {
                    String routeId = safe(route.getId());
                    String vehicleId = safe(route.getVehicleId());
                    List<OrderAssignmentResult> stops = route.getAssignments() != null
                            ? route.getAssignments() : Collections.emptyList();

                    int stopNum = 1;
                    for (OrderAssignmentResult item : stops) {
                        writer.write(formatCsvRow(
                                planId,
                                planStatus,
                                routeId,
                                vehicleId,
                                String.valueOf(stopNum++),
                                safe(item.getOrderId()),
                                safe(item.getStoreId()),
                                String.format(Locale.ROOT, "%.2f", item.getQuantity()),
                                String.valueOf(item.getPriority()),
                                item.getStatus() != null ? item.getStatus().name() : "",
                                safe(item.getTimeWindowId()),
                                safe(item.getWindowStart()),
                                safe(item.getWindowEnd()),
                                safe(item.getReason())
                        ));
                        writer.newLine();
                    }
                }

                List<OrderAssignmentResult> unassigned = plan.getUnassignedOrders() != null
                        ? plan.getUnassignedOrders() : Collections.emptyList();
                for (OrderAssignmentResult item : unassigned) {
                    writer.write(formatCsvRow(
                            planId,
                            planStatus,
                            "",
                            "",
                            "",
                            safe(item.getOrderId()),
                            safe(item.getStoreId()),
                            String.format(Locale.ROOT, "%.2f", item.getQuantity()),
                            String.valueOf(item.getPriority()),
                            item.getStatus() != null ? item.getStatus().name() : "UNPLACED",
                            safe(item.getTimeWindowId()),
                            safe(item.getWindowStart()),
                            safe(item.getWindowEnd()),
                            safe(item.getReason())
                    ));
                    writer.newLine();
                }
            }

            writer.newLine();
            writer.write("Metric,Initial,Final");
            writer.newLine();

            if (optimizationResult != null) {
                ObjectiveScoreBreakdown init = optimizationResult.getInitialScore();
                ObjectiveScoreBreakdown fin = optimizationResult.getFinalScore();
                writeScoreCsvRow(writer, "Total F", init != null ? init.getTotal() : 0.0, fin != null ? fin.getTotal() : 0.0);
                writeScoreCsvRow(writer, "W (Transport Cost)", init != null ? init.getW() : 0.0, fin != null ? fin.getW() : 0.0);
                writeScoreCsvRow(writer, "L (Load Imbalance)", init != null ? init.getL() : 0.0, fin != null ? fin.getL() : 0.0);
                writeScoreCsvRow(writer, "G (Constraint Violations)", init != null ? init.getG() : 0.0, fin != null ? fin.getG() : 0.0);
                writeScoreCsvRow(writer, "T (Time Deviation)", init != null ? init.getT() : 0.0, fin != null ? fin.getT() : 0.0);
                writeScoreCsvRow(writer, "R (Unused Capacity)", init != null ? init.getR() : 0.0, fin != null ? fin.getR() : 0.0);
            }

            if (validationResult != null && !validationResult.isValid()) {
                writer.newLine();
                writer.write("ViolationCode,Message,OrderId,VehicleId,TimeWindowId,StoreId");
                writer.newLine();
                for (ConstraintViolation v : validationResult.getViolations()) {
                    writer.write(formatCsvRow(
                            safe(v.getCode()),
                            safe(v.getMessage()),
                            safe(v.getOrderId()),
                            safe(v.getVehicleId()),
                            safe(v.getTimeWindowId()),
                            safe(v.getStoreId())
                    ));
                    writer.newLine();
                }
            }
        }
    }

    /**
     * Экспортирует итоговый план доставки, проверку ограничений и метрики оптимизации в XLSX.
     */
    public void exportExcel(
            Path destination,
            DeliveryPlan plan,
            ValidationResult validationResult,
            OptimizationResult optimizationResult
    ) throws IOException {
        if (destination == null) {
            throw new IllegalArgumentException("Путь назначения Excel не должен быть null.");
        }
        ensureParentDirectory(destination);

        try (Workbook workbook = new XSSFWorkbook()) {
            CellStyle headerStyle = createHeaderStyle(workbook);
            CellStyle summaryStyle = createSummaryStyle(workbook);

            writeAssignmentsSheet(workbook, headerStyle, summaryStyle, plan);
            writeMetricsAndValidationSheet(workbook, headerStyle, validationResult, optimizationResult);

            try (OutputStream out = Files.newOutputStream(destination)) {
                workbook.write(out);
            }
        }
    }

    private void writeAssignmentsSheet(
            Workbook workbook,
            CellStyle headerStyle,
            CellStyle summaryStyle,
            DeliveryPlan plan
    ) {
        Sheet sheet = workbook.createSheet("Delivery Plan");

        Row headerRow = sheet.createRow(0);
        for (int col = 0; col < ASSIGNMENT_HEADERS.length; col++) {
            Cell cell = headerRow.createCell(col);
            cell.setCellValue(ASSIGNMENT_HEADERS[col]);
            cell.setCellStyle(headerStyle);
        }

        int rowIdx = 1;
        double totalQuantity = 0.0;
        int assignedCount = 0;

        if (plan != null) {
            String planId = safe(plan.getId());
            String planStatus = safe(plan.getStatus());

            List<Route> routes = plan.getRoutes() != null ? plan.getRoutes() : Collections.emptyList();
            for (Route route : routes) {
                String routeId = safe(route.getId());
                String vehicleId = safe(route.getVehicleId());
                List<OrderAssignmentResult> stops = route.getAssignments() != null
                        ? route.getAssignments() : Collections.emptyList();

                int stopNum = 1;
                for (OrderAssignmentResult item : stops) {
                    Row row = sheet.createRow(rowIdx++);
                    row.createCell(0).setCellValue(planId);
                    row.createCell(1).setCellValue(planStatus);
                    row.createCell(2).setCellValue(routeId);
                    row.createCell(3).setCellValue(vehicleId);
                    row.createCell(4).setCellValue(stopNum++);
                    row.createCell(5).setCellValue(safe(item.getOrderId()));
                    row.createCell(6).setCellValue(safe(item.getStoreId()));
                    row.createCell(7).setCellValue(item.getQuantity());
                    row.createCell(8).setCellValue(item.getPriority());
                    row.createCell(9).setCellValue(item.getStatus() != null ? item.getStatus().name() : "");
                    row.createCell(10).setCellValue(safe(item.getTimeWindowId()));
                    row.createCell(11).setCellValue(safe(item.getWindowStart()));
                    row.createCell(12).setCellValue(safe(item.getWindowEnd()));
                    row.createCell(13).setCellValue(safe(item.getReason()));

                    totalQuantity += item.getQuantity();
                    assignedCount++;
                }
            }

            List<OrderAssignmentResult> unassigned = plan.getUnassignedOrders() != null
                    ? plan.getUnassignedOrders() : Collections.emptyList();
            for (OrderAssignmentResult item : unassigned) {
                Row row = sheet.createRow(rowIdx++);
                row.createCell(0).setCellValue(planId);
                row.createCell(1).setCellValue(planStatus);
                row.createCell(2).setCellValue("");
                row.createCell(3).setCellValue("");
                row.createCell(4).setCellValue("");
                row.createCell(5).setCellValue(safe(item.getOrderId()));
                row.createCell(6).setCellValue(safe(item.getStoreId()));
                row.createCell(7).setCellValue(item.getQuantity());
                row.createCell(8).setCellValue(item.getPriority());
                row.createCell(9).setCellValue(item.getStatus() != null ? item.getStatus().name() : "UNPLACED");
                row.createCell(10).setCellValue(safe(item.getTimeWindowId()));
                row.createCell(11).setCellValue(safe(item.getWindowStart()));
                row.createCell(12).setCellValue(safe(item.getWindowEnd()));
                row.createCell(13).setCellValue(safe(item.getReason()));
            }
        }

        Row totalRow = sheet.createRow(rowIdx + 1);
        Cell labelCell = totalRow.createCell(0);
        labelCell.setCellValue("Total Assigned Orders: " + assignedCount);
        labelCell.setCellStyle(summaryStyle);

        Cell qtyLabelCell = totalRow.createCell(6);
        qtyLabelCell.setCellValue("Total Quantity:");
        qtyLabelCell.setCellStyle(summaryStyle);

        Cell qtyValueCell = totalRow.createCell(7);
        qtyValueCell.setCellValue(totalQuantity);
        qtyValueCell.setCellStyle(summaryStyle);

        for (int col = 0; col < ASSIGNMENT_HEADERS.length; col++) {
            sheet.autoSizeColumn(col);
        }
    }

    private void writeMetricsAndValidationSheet(
            Workbook workbook,
            CellStyle headerStyle,
            ValidationResult validationResult,
            OptimizationResult optimizationResult
    ) {
        Sheet sheet = workbook.createSheet("Optimization & Validation");

        Row header = sheet.createRow(0);
        String[] headers = {"Component", "Initial Value", "Final Value", "Delta"};
        for (int i = 0; i < headers.length; i++) {
            Cell cell = header.createCell(i);
            cell.setCellValue(headers[i]);
            cell.setCellStyle(headerStyle);
        }

        int rowIdx = 1;
        if (optimizationResult != null) {
            ObjectiveScoreBreakdown init = optimizationResult.getInitialScore();
            ObjectiveScoreBreakdown fin = optimizationResult.getFinalScore();
            rowIdx = writeScoreExcelRow(sheet, rowIdx, "Total Objective F",
                    init != null ? init.getTotal() : 0.0, fin != null ? fin.getTotal() : 0.0);
            rowIdx = writeScoreExcelRow(sheet, rowIdx, "W (Transport Cost)",
                    init != null ? init.getW() : 0.0, fin != null ? fin.getW() : 0.0);
            rowIdx = writeScoreExcelRow(sheet, rowIdx, "L (Load Imbalance)",
                    init != null ? init.getL() : 0.0, fin != null ? fin.getL() : 0.0);
            rowIdx = writeScoreExcelRow(sheet, rowIdx, "G (Violations Penalty)",
                    init != null ? init.getG() : 0.0, fin != null ? fin.getG() : 0.0);
            rowIdx = writeScoreExcelRow(sheet, rowIdx, "T (Time Deviation)",
                    init != null ? init.getT() : 0.0, fin != null ? fin.getT() : 0.0);
            rowIdx = writeScoreExcelRow(sheet, rowIdx, "R (Unused Capacity)",
                    init != null ? init.getR() : 0.0, fin != null ? fin.getR() : 0.0);

            Row iterRow = sheet.createRow(rowIdx++);
            iterRow.createCell(0).setCellValue("Iterations Performed");
            iterRow.createCell(1).setCellValue(optimizationResult.getIterationsPerformed());

            Row impRow = sheet.createRow(rowIdx++);
            impRow.createCell(0).setCellValue("Accepted Improvements");
            impRow.createCell(1).setCellValue(optimizationResult.getAcceptedImprovements());
        }

        rowIdx++;
        Row valHeader = sheet.createRow(rowIdx++);
        valHeader.createCell(0).setCellValue("Hard Constraints Valid");
        valHeader.createCell(1).setCellValue(validationResult == null || validationResult.isValid());

        if (validationResult != null && !validationResult.isValid()) {
            Row vCols = sheet.createRow(rowIdx++);
            String[] vHeaders = {"Code", "Message", "Order ID", "Vehicle ID", "Time Window ID", "Store ID"};
            for (int i = 0; i < vHeaders.length; i++) {
                Cell cell = vCols.createCell(i);
                cell.setCellValue(vHeaders[i]);
                cell.setCellStyle(headerStyle);
            }

            for (ConstraintViolation v : validationResult.getViolations()) {
                Row vRow = sheet.createRow(rowIdx++);
                vRow.createCell(0).setCellValue(safe(v.getCode()));
                vRow.createCell(1).setCellValue(safe(v.getMessage()));
                vRow.createCell(2).setCellValue(safe(v.getOrderId()));
                vRow.createCell(3).setCellValue(safe(v.getVehicleId()));
                vRow.createCell(4).setCellValue(safe(v.getTimeWindowId()));
                vRow.createCell(5).setCellValue(safe(v.getStoreId()));
            }
        }

        for (int col = 0; col < 6; col++) {
            sheet.autoSizeColumn(col);
        }
    }

    private int writeScoreExcelRow(Sheet sheet, int rowIdx, String label, double initialVal, double finalVal) {
        Row row = sheet.createRow(rowIdx);
        row.createCell(0).setCellValue(label);
        row.createCell(1).setCellValue(initialVal);
        row.createCell(2).setCellValue(finalVal);
        row.createCell(3).setCellValue(finalVal - initialVal);
        return rowIdx + 1;
    }

    private void writeScoreCsvRow(BufferedWriter writer, String label, double initialVal, double finalVal)
            throws IOException {
        writer.write(formatCsvRow(
                label,
                String.format(Locale.ROOT, "%.4f", initialVal),
                String.format(Locale.ROOT, "%.4f", finalVal)
        ));
        writer.newLine();
    }

    private CellStyle createHeaderStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        Font font = workbook.createFont();
        font.setBold(true);
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        style.setBorderBottom(BorderStyle.THIN);
        return style;
    }

    private CellStyle createSummaryStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        Font font = workbook.createFont();
        font.setBold(true);
        style.setFont(font);
        return style;
    }

    private void ensureParentDirectory(Path destination) throws IOException {
        Path parent = destination.toAbsolutePath().getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
    }

    private String formatCsvRow(String... values) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(escapeCsv(values[i]));
        }
        return sb.toString();
    }

    private String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private String safe(String value) {
        return value != null ? value : "";
    }
}