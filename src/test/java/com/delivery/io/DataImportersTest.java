package com.delivery.io;

import com.delivery.dto.InitializationData;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataImportersTest {

    @TempDir
    Path tempDir;

    @Test
    void importsDefaultJsonFile() throws Exception {
        JsonImporter<InitializationData> importer = new JsonImporter<>(InitializationData.class);
        InitializationData data = importer.importData(Paths.get("data", "input", "delivery-data.json"));

        assertNotNull(data);
        assertEquals(6, data.getStores().size());
        assertEquals(9, data.getOrders().size());
        assertEquals(4, data.getVehicles().size());
        assertEquals(14, data.getTimeWindows().size());
        assertEquals("S001", data.getStores().get(0).getId());
    }

    @Test
    void importsExcelWorkbook() throws Exception {
        Path xlsx = tempDir.resolve("input.xlsx");
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet stores = wb.createSheet("Stores");
            Row sh = stores.createRow(0);
            sh.createCell(0).setCellValue("id");
            sh.createCell(1).setCellValue("name");
            sh.createCell(2).setCellValue("address");
            sh.createCell(3).setCellValue("latitude");
            sh.createCell(4).setCellValue("longitude");
            Row sr = stores.createRow(1);
            sr.createCell(0).setCellValue("S100");
            sr.createCell(1).setCellValue("Магазин Тест");
            sr.createCell(2).setCellValue("ул. Ленина, 1");
            sr.createCell(3).setCellValue(55.75);
            sr.createCell(4).setCellValue(37.61);

            Sheet orders = wb.createSheet("Orders");
            orders.createRow(0).createCell(0).setCellValue("id");
            Row or = orders.createRow(1);
            or.createCell(0).setCellValue("O100");
            or.createCell(1).setCellValue("P1");
            or.createCell(2).setCellValue(25);
            or.createCell(3).setCellValue("S100");
            or.createCell(4).setCellValue(1);

            Sheet vehicles = wb.createSheet("Vehicles");
            vehicles.createRow(0).createCell(0).setCellValue("id");
            Row vr = vehicles.createRow(1);
            vr.createCell(0).setCellValue("V100");
            vr.createCell(1).setCellValue(120.0);
            vr.createCell(2).setCellValue(30.0);
            vr.createCell(3).setCellValue(true);

            Sheet windows = wb.createSheet("TimeWindows");
            windows.createRow(0).createCell(0).setCellValue("id");
            Row wr = windows.createRow(1);
            wr.createCell(0).setCellValue("TW100");
            wr.createCell(1).setCellValue("S100");
            wr.createCell(2).setCellValue("10:00");
            wr.createCell(3).setCellValue("13:00");

            try (OutputStream out = Files.newOutputStream(xlsx)) {
                wb.write(out);
            }
        }

        ExcelImporter importer = new ExcelImporter();
        InitializationData data = importer.importData(xlsx);

        assertEquals(1, data.getStores().size());
        assertEquals("S100", data.getStores().get(0).getId());
        assertEquals(25, data.getOrders().get(0).getQuantity());
        assertTrue(data.getVehicles().get(0).getAvailable());
        assertEquals("10:00", data.getTimeWindows().get(0).getStart());
    }

    @Test
    void throwsOnMissingExcelFile() {
        ExcelImporter importer = new ExcelImporter();
        assertThrows(IllegalArgumentException.class,
                () -> importer.importData(tempDir.resolve("non-existent.xlsx")));
    }
}
