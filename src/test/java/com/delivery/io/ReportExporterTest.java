package com.delivery.io;

import com.delivery.domain.enums.OrderStatus;
import com.delivery.domain.model.DeliveryPlan;
import com.delivery.domain.model.Route;
import com.delivery.dto.ObjectiveScoreBreakdown;
import com.delivery.dto.OptimizationResult;
import com.delivery.dto.OrderAssignmentResult;
import com.delivery.services.validation.ValidationResult;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportExporterTest {

    @TempDir
    Path tempDir;

    @Test
    void exportsCsvAndExcelReports() throws Exception {
        OrderAssignmentResult item = new OrderAssignmentResult();
        item.setOrderId("O001");
        item.setStoreId("S001");
        item.setQuantity(15);
        item.setPriority(1);
        item.setStatus(OrderStatus.ASSIGNED);
        item.setVehicleId("V001");
        item.setTimeWindowId("TW001");
        item.setWindowStart("09:00");
        item.setWindowEnd("12:00");
        item.setReason("Назначение согласовано");

        Route route = new Route("ROUTE-V001", "V001");
        route.addAssignment(item);

        DeliveryPlan plan = new DeliveryPlan("PLAN-TEST", "OPTIMIZED");
        plan.addRoute(route);

        OptimizationResult optResult = new OptimizationResult();
        optResult.setOptimizedPlan(plan);
        optResult.setInitialScore(new ObjectiveScoreBreakdown(25.5, 0.0, 0.0, 0.0, 0.85, 26.35));
        optResult.setFinalScore(new ObjectiveScoreBreakdown(25.5, 0.0, 0.0, 0.0, 0.85, 26.35));
        optResult.setIterationsPerformed(15);
        optResult.setAcceptedImprovements(0);

        ReportExporter exporter = new ReportExporter();
        Path csvPath = tempDir.resolve("delivery-plan.csv");
        Path xlsxPath = tempDir.resolve("delivery-plan.xlsx");

        exporter.exportCsv(csvPath, plan, ValidationResult.ok(), optResult);
        exporter.exportExcel(xlsxPath, plan, ValidationResult.ok(), optResult);

        assertTrue(Files.exists(csvPath));
        String csvContent = Files.readString(csvPath);
        assertTrue(csvContent.contains("PLAN-TEST"));
        assertTrue(csvContent.contains("O001"));
        assertTrue(csvContent.contains("26.3500"));

        assertTrue(Files.exists(xlsxPath));
        try (InputStream in = Files.newInputStream(xlsxPath);
             Workbook wb = new XSSFWorkbook(in)) {
            assertEquals(2, wb.getNumberOfSheets());
            assertEquals("Delivery Plan", wb.getSheetName(0));
            assertEquals("Optimization & Validation", wb.getSheetName(1));
            assertEquals("O001", wb.getSheetAt(0).getRow(1).getCell(5).getStringCellValue());
        }
    }
}