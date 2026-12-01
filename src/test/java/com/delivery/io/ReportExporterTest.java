package com.delivery.io;

import com.delivery.domain.model.*;
import com.delivery.dto.InitializationData;
import com.delivery.dto.export.ReportSnapshot;
import com.delivery.dto.optimization.*;
import com.delivery.dto.scheduling.*;
import com.delivery.dto.validation.*;
import com.delivery.infrastructure.persistence.FileStorage;
import com.delivery.services.scheduling.PlanAssembler;
import com.delivery.services.validation.ConstraintValidationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ReportExporterTest {
    @TempDir Path temp;

    private ReportSnapshot snapshot() {
        Store store = new Store(); store.setId("S"); store.setName("Магазин у дома");
        Order order = new Order(); order.setId("0001"); order.setQuantity(5); order.setStoreId("S");
        Vehicle vehicle = new Vehicle(); vehicle.setId("V"); vehicle.setCapacity(10); vehicle.setAvailable(true);
        TimeWindow window = new TimeWindow(); window.setId("TW"); window.setStoreId("S"); window.setStart("23:00"); window.setEnd("24:00");
        InitializationData input = new InitializationData();
        input.setStores(List.of(store)); input.setOrders(List.of(order)); input.setVehicles(List.of(vehicle)); input.setTimeWindows(List.of(window));
        var assignment = new DeliveryAssignment("key", "0001", "S", "V", "TW", 5, 1410, 1440);
        DeliveryPlan plan = PlanAssembler.assemble("plan", List.of(OrderPlanningResult.assigned(assignment)));
        plan.setValidationReport(new ConstraintValidationService().validate(plan, input, new PlanningOptions(30)));
        PlanScore score = new PlanScore(0, 0, 0, 0, 0, 0, .5, .05);
        plan.setOptimizationReport(new OptimizationReport(score, score, 1, 0, "LOCAL_MINIMUM", false));
        return new ReportSnapshot(1, plan, input, new PlanningOptions(30), OptimizationOptions.defaults(), null);
    }

    @Test void writesCoherentJsonCsvAndTypedExcelWithoutReplacingPreviousReports() throws Exception {
        ReportSnapshot source = snapshot();
        Path first = new ReportService().save(source, temp);
        Path second = new ReportService().save(source, temp);
        assertNotEquals(first, second);
        try (var files = Files.list(first)) {
            assertEquals(Set.of("plan.json", "delivery-plan.xlsx", "summary.csv", "assignments.csv", "routes.csv", "violations.csv", "optimization.csv"),
                    new HashSet<>(files.map(p -> p.getFileName().toString()).toList()));
        }
        ReportSnapshot restored = new ObjectMapper().readValue(first.resolve("plan.json").toFile(), ReportSnapshot.class);
        assertEquals(source.plan().getResults(), restored.plan().getResults());
        assertTrue(restored.plan().getValidationReport().isValid());
        assertEquals(1, restored.schemaVersion());
        try (Workbook workbook = WorkbookFactory.create(first.resolve("delivery-plan.xlsx").toFile())) {
            assertEquals(5, workbook.getNumberOfSheets());
            Sheet sheet = workbook.getSheet("Назначения");
            Row row = sheet.getRow(4);
            assertEquals(CellType.STRING, row.getCell(0).getCellType());
            assertEquals("0001", row.getCell(0).getStringCellValue());
            assertEquals(CellType.NUMERIC, row.getCell(6).getCellType());
            assertEquals(5, row.getCell(6).getNumericCellValue());
            assertEquals(1410 / 1440.0, row.getCell(7).getNumericCellValue(), 1e-12);
            assertEquals(1, row.getCell(8).getNumericCellValue());
            assertEquals("[h]:mm", row.getCell(8).getCellStyle().getDataFormatString());
            assertEquals(1, row.getCell(10).getNumericCellValue()); // Конец исходного окна 24:00.
            assertEquals(CellType.BLANK, row.getCell(11).getCellType());
            assertEquals(CellType.BLANK, workbook.getSheet("Сводка").getRow(17).getCell(1).getCellType());
            assertNotNull(sheet.getPaneInformation());
            assertEquals(4, sheet.getPaneInformation().getHorizontalSplitPosition());
            assertEquals(1, workbook.getSheet("Маршруты").getRow(4).getCell(2).getNumericCellValue());
            assertEquals(.05, workbook.getSheet("Оптимизация").getRow(11).getCell(2).getNumericCellValue());
        }
        String csv = Files.readString(first.resolve("assignments.csv"), StandardCharsets.UTF_8);
        assertTrue(csv.startsWith("\ufeff\"Заказ\";"));
        assertTrue(csv.contains("\"23:30\";\"24:00\";\"23:00\";\"24:00\""));
    }

    @Test void preservesQuotesNewlinesAndRussianTextWithoutExecutingCellFormulas() throws Exception {
        ReportSnapshot source = snapshot();
        source.input().getStores().get(0).setName("=1+2");
        String reason = "=1+2; \"Нет места\"\nПовторная строка";
        source.plan().setResults(List.of(OrderPlanningResult.unplaced("0001", reason)));
        source.plan().setRoutes(List.of()); source.plan().setStatus("UNPLACED");
        Path report = new ReportService().save(source, temp);
        String csv = Files.readString(report.resolve("assignments.csv"));
        assertTrue(csv.contains("\"'=1+2\""));
        assertTrue(csv.contains("\"'=1+2; \"\"Нет места\"\"\nПовторная строка\""));
        try (Workbook workbook = WorkbookFactory.create(report.resolve("delivery-plan.xlsx").toFile())) {
            Row row = workbook.getSheet("Назначения").getRow(4);
            assertEquals(CellType.STRING, row.getCell(3).getCellType());
            assertEquals("=1+2", row.getCell(3).getStringCellValue());
            assertEquals(reason, row.getCell(11).getStringCellValue());
            assertTrue(row.getHeightInPoints() > 23);
        }
        var restored = new ObjectMapper().readValue(report.resolve("plan.json").toFile(), ReportSnapshot.class);
        assertEquals(reason, restored.plan().getResults().get(0).reason());
    }

    @Test void exportsPartialRejectedAndFailedPlansWithExplicitDiagnostics() throws Exception {
        ReportSnapshot source = snapshot();
        var assignment = source.plan().getResults().get(0);
        source.plan().setResults(List.of(assignment, OrderPlanningResult.unplaced("OTHER", "Нет окна")));
        source.plan().setStatus("PARTIAL");
        Path partial = new ReportService().save(source, temp);
        assertTrue(Files.readString(partial.resolve("assignments.csv")).contains("Нет окна"));
        source.plan().setStatus("REQUIRES_REPLANNING");
        source.plan().setValidationReport(new ValidationReport(List.of(new ConstraintViolation(
                ConstraintCode.MISSING_ROUTE_STOP, "0001", "V", "Остановка отсутствует"))));
        Path rejected = new ReportService().save(source, temp);
        assertTrue(Files.readString(rejected.resolve("summary.csv")).contains("Диагностический отчёт. План не завершён"));
        try (Workbook workbook = WorkbookFactory.create(rejected.resolve("delivery-plan.xlsx").toFile())) {
            Row violation = workbook.getSheet("Нарушения").getRow(4);
            assertEquals("MISSING_ROUTE_STOP", violation.getCell(0).getStringCellValue());
            assertEquals("Остановка отсутствует", violation.getCell(3).getStringCellValue());
        }
        source.plan().setStatus("FAILED"); source.plan().setValidationReport(null); source.plan().setOptimizationReport(null);
        Path failed = new ReportService().save(new ReportSnapshot(1, source.plan(), source.input(), source.planningOptions(), source.optimizationOptions(), "Не подтверждён сброс"), temp);
        assertTrue(Files.readString(failed.resolve("summary.csv")).contains("Не подтверждён сброс"));
        try (Workbook workbook = WorkbookFactory.create(failed.resolve("delivery-plan.xlsx").toFile())) {
            assertTrue(workbook.getSheet("Нарушения").getRow(1).getCell(0).getStringCellValue().contains("неопределённо"));
            assertTrue(workbook.getSheet("Оптимизация").getRow(1).getCell(0).getStringCellValue().contains("не завершена"));
        }
    }

    @Test void removesUnpublishedFilesAfterWriterFailureAndPreservesExistingReports() throws Exception {
        Path existing = new ReportService().save(snapshot(), temp);
        byte[] previous = Files.readAllBytes(existing.resolve("plan.json"));
        ReportExporter broken = new ReportExporter() {
            @Override public void exportExcel(ReportSnapshot snapshot, Path destination) throws IOException {
                throw new IOException("Имитация ошибки записи Excel");
            }
        };
        assertThrows(IOException.class, () -> new ReportService(new FileStorage(), broken).save(snapshot(), temp));
        assertArrayEquals(previous, Files.readAllBytes(existing.resolve("plan.json")));
        try (var files = Files.list(temp)) { assertEquals(List.of(existing), files.toList()); }
    }

    @Test void refusesExistingFilesAndInvalidOutputDirectory() throws Exception {
        Path file = temp.resolve("report.xlsx");
        new ReportExporter().exportExcel(snapshot(), file);
        byte[] saved = Files.readAllBytes(file);
        assertThrows(FileAlreadyExistsException.class, () -> new ReportExporter().exportExcel(snapshot(), file));
        assertArrayEquals(saved, Files.readAllBytes(file));
        assertThrows(IOException.class, () -> new ReportService().save(snapshot(), file));
        new ReportExporter().exportCsv(snapshot(), temp);
        String csv = Files.readString(temp.resolve("summary.csv"));
        assertThrows(FileAlreadyExistsException.class, () -> new ReportExporter().exportCsv(snapshot(), temp));
        assertEquals(csv, Files.readString(temp.resolve("summary.csv")));
    }

    @Test void legacyAndTravelSnapshotsHaveDistinctModelMetadata() throws Exception {
        var old = snapshot();
        var legacy = new ReportService().save(old, temp);
        var current = new ReportService().save(new ReportSnapshot(2, old.plan(), old.input(), old.planningOptions(), old.optimizationOptions(), null), temp);
        assertTrue(Files.readString(legacy.resolve("summary.csv")).contains("В снимке схемы 1 перемещения не моделировались"));
        assertTrue(Files.readString(current.resolve("summary.csv")).contains("По координатам магазинов"));
        assertEquals(2, new ObjectMapper().readValue(current.resolve("plan.json").toFile(), ReportSnapshot.class).schemaVersion());
    }

    @Test void emptyPlanStillHasReadableHeadersAndSummary() throws Exception {
        ReportSnapshot source = snapshot(); source.plan().setResults(List.of()); source.plan().setRoutes(List.of());
        source.input().setOrders(List.of());
        Path output = new ReportService().save(source, temp);
        try (XSSFWorkbook workbook = new XSSFWorkbook(output.resolve("delivery-plan.xlsx").toFile())) {
            assertEquals(3, workbook.getSheet("Назначения").getLastRowNum());
            assertEquals("Заказ", workbook.getSheet("Назначения").getRow(3).getCell(0).getStringCellValue());
            assertTrue(workbook.getSheet("Назначения").getCTWorksheet().isSetAutoFilter());
        }
    }
}
